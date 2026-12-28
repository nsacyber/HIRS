package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.manager.ComponentAttributeRepository;
import hirs.attestationca.persist.entity.manager.ComponentResultRepository;
import hirs.attestationca.persist.entity.userdefined.PolicySettings;
import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.attributes.ComponentAttributeResult;
import hirs.attestationca.persist.entity.userdefined.info.HardwareInfo;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.utils.enums.DeviceInfoEnums;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.asn1.ASN1Encoding;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERUTF8String;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.util.encoders.Hex;
import paccor.cert.PlatformCertificate;
import paccor.cert.SubjectAlternativeNameHelper;
import paccor.json.HardwareManifestJsonHelper;
import paccor.tcg.credential.ComponentClassTrait;
import paccor.tcg.credential.StatusTrait;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.Trait;
import paccor.tcg.credential.TraitCollection;
import paccor.tcg.credential.TraitMap;
import paccor.tcg.credential.UTF8StringTrait;
import paccor.validator.ComponentDifference;
import paccor.validator.ComponentMatcher;
import paccor.validator.ComponentValidationReport;
import paccor.validator.ComponentValidationResult;
import paccor.validator.ComponentValidationService;
import paccor.validator.TraitDifference;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static hirs.attestationca.persist.enums.AppraisalStatus.Status.FAIL;
import static hirs.attestationca.persist.enums.AppraisalStatus.Status.PASS;

/**
 * Checks a device's platform identity and components against its platform certificates with paccor's component
 * validation. paccor reads the certificates, applies the deltas of a chain and pairs the components under the ACA's
 * policy. HIRS records which certified components failed, for the certificate details page.
 */
@Slf4j
public final class PlatformAttributeValidator {

    /**
     * The message when the device reported no components.
     */
    public static final String NO_COMPONENTS =
            "Can't validate platform credential attributes without a list of device components";

    private static final String LC_UNKNOWN = "unknown";

    private static final String NOT_MATCHED = "No matching device component";

    private static final Map<ASN1ObjectIdentifier, String> ATTRIBUTE_NAMES = Map.of(
            TCGObjectIdentifier.tcgTrCatComponentManufacturer, ComponentResult.ATTRIBUTE_MANUFACTURER,
            TCGObjectIdentifier.tcgTrCatComponentModel, ComponentResult.ATTRIBUTE_MODEL,
            TCGObjectIdentifier.tcgTrCatComponentSerial, ComponentResult.ATTRIBUTE_SERIAL,
            TCGObjectIdentifier.tcgTrCatComponentRevision, ComponentResult.ATTRIBUTE_REVISION);

    private PlatformAttributeValidator() {
    }

    /**
     * The ACA policy settings that shape attribute validation.
     *
     * @param ignoreRevision             leave component revisions out of matching
     * @param ignorePcieVpd              leave the VPD segment of PCIe values out of matching
     * @param allowUncertifiedComponents accept device components the platform certificates do not list
     * @param acceptExpired              accept expired previous platform certificates
     */
    public record Policy(boolean ignoreRevision, boolean ignorePcieVpd, boolean allowUncertifiedComponents,
                         boolean acceptExpired) {

        /**
         * The attribute validation policy of the ACA's policy settings.
         *
         * @param settings the policy settings
         * @return the attribute validation policy
         */
        public static Policy of(final PolicySettings settings) {
            return new Policy(settings.isIgnoreRevisionEnabled(), settings.isIgnorePcieVpdEnabled(),
                    settings.isAllowUncertifiedComponentsEnabled(), settings.isExpiredCertificateValidationEnabled());
        }

        /**
         * paccor's component matcher for this policy: normalized values, without revisions or PCIe VPD when ignored.
         *
         * @return the component matcher
         */
        ComponentMatcher matcher() {
            ComponentMatcher.Options options = ComponentMatcher.configure().ignorePcieVpd(ignorePcieVpd);
            if (ignoreRevision) {
                options.ignoredCategory(TCGObjectIdentifier.tcgTrCatComponentRevision);
            }
            return options.build();
        }
    }

    /**
     * Validates the device against a platform certificate chain.
     *
     * @param base                         the base or rebase platform credential
     * @param deltas                       the delta platform credentials of the chain, possibly empty
     * @param deviceInfoReport             the device's report, with its hardware and paccor output
     * @param caCertificates               CA certificates that may have issued the previous certificates
     * @param componentResultRepository    the certificates' component results
     * @param componentAttributeRepository where to save the attribute results
     * @param provisionSessionId           this provisioning session
     * @param policy                       the attribute validation policy
     * @return the result of the validation
     * @throws IOException if a platform credential cannot be read
     */
    public static AppraisalStatus validate(final PlatformCredential base,
                                           final Collection<PlatformCredential> deltas,
                                           final DeviceInfoReport deviceInfoReport,
                                           final List<X509CertificateHolder> caCertificates,
                                           final ComponentResultRepository componentResultRepository,
                                           final ComponentAttributeRepository componentAttributeRepository,
                                           final UUID provisionSessionId,
                                           final Policy policy) throws IOException {
        Optional<HardwareManifestJsonHelper> reported = readManifest(deviceInfoReport.getPaccorOutputString());
        if (reported.map(SupplyChainCredentialValidator::manifestComponents).filter(c -> !c.isEmpty()).isEmpty()) {
            return new AppraisalStatus(FAIL, NO_COMPONENTS);
        }

        List<PlatformCredential> chain = newestFirst(base, deltas);
        PlatformCredential current = chain.getFirst();
        PlatformCertificate certificate = current.getPlatformCertificate();
        List<PlatformCertificate> previous = new ArrayList<>();
        for (PlatformCredential credential : chain.subList(1, chain.size())) {
            previous.add(credential.getPlatformCertificate());
        }

        ComponentMatcher matcher = policy.matcher();
        TraitMap certified = SubjectAlternativeNameHelper.extractPlatformTraits(
                certificate.subjectAlternativeNames(), certificate.resolvedSpecVersion());
        Map<String, Trait<?, ?>> identity = platformIdentity(deviceInfoReport.getHardwareInfo(), certified, matcher);
        HardwareManifestJsonHelper manifest = reported.get().toBuilder()
                .platformTraits(TraitMap.fromTraits(List.copyOf(identity.values())))
                .build();

        ComponentValidationResult result = ComponentValidationService.builder()
                .previousCertificates(previous)
                .issuerCandidates(caCertificates)
                .trustAnchors(CredentialValidator.selfSigned(caCertificates))
                .componentMatcher(matcher)
                .allowUncertifiedComponents(policy.allowUncertifiedComponents())
                .validityPolicy(CredentialValidator.validityPolicy(policy.acceptExpired()))
                .build()
                .validateDetailed(certificate, manifest);

        StringBuilder message = new StringBuilder();
        identity.forEach((field, trait) -> {
            if (certified == null || !matcher.covers(TraitMap.fromTraits(List.of(trait)), certified)) {
                message.append(String.format("Platform %s did not match%n", field));
            }
        });

        Optional<ComponentValidationReport> comparison = result.comparison();
        List<String> comparisonIssues = comparison.map(ComponentValidationReport::issues).orElse(List.of());
        result.issues().stream()
                .filter(issue -> !comparisonIssues.contains(issue))
                .filter(issue -> !issue.startsWith("The certificate's platform identifiers"))
                .forEach(issue -> message.append(issue).append(System.lineSeparator()));
        if (!result.platformIdentifiersOk() && message.isEmpty()) {
            message.append(String.format("Platform identity did not match%n"));
        }

        boolean componentsOk = comparison.map(report -> recordComponentResults(report, chain, policy,
                componentResultRepository, componentAttributeRepository, provisionSessionId, message))
                .orElse(false);
        boolean chainOk = previous.isEmpty() || result.materialized().isPresent();

        if (result.platformIdentifiersOk() && chainOk && componentsOk) {
            return new AppraisalStatus(PASS, SupplyChainCredentialValidator.PLATFORM_ATTRIBUTES_VALID);
        }
        return new AppraisalStatus(FAIL, message.toString());
    }

    /**
     * Records the certified components the device lacks and reports them, and the device's components the
     * certificates do not list, in the message.
     *
     * @param report                       paccor's component comparison
     * @param chain                        the chain's certificates, newest first
     * @param policy                       the attribute validation policy
     * @param componentResultRepository    the certificates' component results
     * @param componentAttributeRepository where to save the attribute results
     * @param provisionSessionId           this provisioning session
     * @param message                      the validation message to add to
     * @return whether the components pass under the policy, as paccor's comparison decided with it
     */
    private static boolean recordComponentResults(final ComponentValidationReport report,
                                                  final List<PlatformCredential> chain,
                                                  final Policy policy,
                                                  final ComponentResultRepository componentResultRepository,
                                                  final ComponentAttributeRepository componentAttributeRepository,
                                                  final UUID provisionSessionId,
                                                  final StringBuilder message) {
        List<TraitMap> notOnDevice = report.match().unmatchedActual();
        List<TraitMap> notCertified = report.match().unmatchedExpected();
        Map<String, ComponentResult> rows = componentResults(chain, componentResultRepository);
        Map<String, ComponentDifference> differences = new LinkedHashMap<>();
        report.differences().forEach(difference -> differences.put(traitKey(difference.actual()), difference));

        if (!notOnDevice.isEmpty()) {
            message.append(String.format("There are %d certified component(s) not found on the device%n",
                    notOnDevice.size()));
        }
        int mismatchedAttributes = 0;
        for (TraitMap component : notOnDevice) {
            String key = traitKey(component);
            Optional<ComponentResult> row = Optional.ofNullable(rows.get(key));
            UUID componentId = row.map(ComponentResult::getId).orElse(null);
            String registryType = row.map(ComponentResult::getComponentClassRegistryType).orElse(null);
            List<TraitDifference> traitDifferences = Optional.ofNullable(differences.get(key))
                    .map(ComponentDifference::differences)
                    .orElse(List.of());
            message.append("Component not found: ").append(describe(component));
            if (traitDifferences.isEmpty()) {
                componentAttributeRepository.save(new ComponentAttributeResult(componentId, provisionSessionId,
                        "Component", NOT_MATCHED, registryType));
            } else {
                message.append("; closest device component differs in ").append(
                        traitDifferences.stream().map(TraitDifference::detail).collect(Collectors.joining("; ")));
                for (TraitDifference difference : traitDifferences) {
                    ComponentAttributeResult attributeResult = new ComponentAttributeResult(componentId,
                            provisionSessionId, String.join(", ", difference.actual()),
                            String.join(", ", difference.expected()), registryType);
                    attributeResult.setAttribute(Optional.ofNullable(ATTRIBUTE_NAMES.get(difference.category()))
                            .orElseGet(difference::categoryName));
                    componentAttributeRepository.save(attributeResult);
                    mismatchedAttributes++;
                }
            }
            message.append(System.lineSeparator());
        }
        if (mismatchedAttributes > 0) {
            message.append(String.format("%d attribute(s) mismatched%n", mismatchedAttributes));
        }

        if (!notCertified.isEmpty()) {
            if (policy.allowUncertifiedComponents()) {
                notCertified.forEach(component ->
                        log.info("Device component not in the platform certificate (allowed): {}",
                                describe(component)));
            } else {
                message.append(String.format(
                        "There are %d device component(s) not listed in the platform certificate(s)%n",
                        notCertified.size()));
                notCertified.forEach(component -> message.append("Component not certified: ")
                        .append(describe(component)).append(System.lineSeparator()));
            }
        }
        return report.ok();
    }

    /**
     * The platform identity HIRS compares, in the device's values, keyed by field name. Manufacturer and model are
     * always compared; the version only when both the device and the certificate state one; the serial only when the
     * certificate states one, matching either the device's system or baseboard serial.
     *
     * @param hardware  the hardware the device reports
     * @param certified the certificate's platform identifiers, possibly null
     * @param matcher   the component matcher, to compare serials
     * @return the platform identifier traits to compare
     */
    private static Map<String, Trait<?, ?>> platformIdentity(final HardwareInfo hardware, final TraitMap certified,
                                                            final ComponentMatcher matcher) {
        TraitCollection certifiedTraits = Optional.ofNullable(certified).map(TraitCollection::from)
                .orElseGet(TraitCollection::empty);
        Map<String, Trait<?, ?>> identity = new LinkedHashMap<>();
        identity.put("manufacturer", platformTrait(certifiedTraits,
                TCGObjectIdentifier.tcgTrCatPlatformManufacturer, hardware.getManufacturer()));
        identity.put("model", platformTrait(certifiedTraits,
                TCGObjectIdentifier.tcgTrCatPlatformModel, hardware.getProductName()));
        Optional<String> certifiedVersion =
                certifiedTraits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatPlatformVersion);
        if (certifiedVersion.filter(version -> !isNotSpecifiedOrUnknown(version)).isPresent()
                && !isNotSpecifiedOrUnknown(hardware.getVersion())) {
            identity.put("version", platformTrait(certifiedTraits,
                    TCGObjectIdentifier.tcgTrCatPlatformVersion, hardware.getVersion()));
        } else {
            log.warn("The Platform Certificate System version was {} and the reported Device System Information "
                    + "version was {}, therefore this check is skipped...",
                    certifiedVersion.orElse(null), hardware.getVersion());
        }
        if (certifiedTraits.containsCategory(TCGObjectIdentifier.tcgTrCatPlatformSerial)) {
            List<Trait<?, ?>> serials = Stream.of(hardware.getSystemSerialNumber(),
                            hardware.getBaseboardSerialNumber())
                    .filter(StringUtils::isNotBlank)
                    .<Trait<?, ?>>map(serial -> platformTrait(certifiedTraits,
                            TCGObjectIdentifier.tcgTrCatPlatformSerial, serial))
                    .toList();
            serials.stream()
                    .filter(serial -> matcher.covers(TraitMap.fromTraits(List.of(serial)), certified))
                    .findFirst()
                    .or(() -> serials.stream().findFirst())
                    .ifPresent(serial -> identity.put("serial", serial));
        }
        return identity;
    }

    /**
     * A platform identifier trait with the device's value.
     *
     * @param certified the certificate's platform identifiers
     * @param category  the identifier's trait category
     * @param value     the device's value
     * @return the trait
     */
    private static Trait<?, ?> platformTrait(final TraitCollection certified, final ASN1ObjectIdentifier category,
                                             final String value) {
        UTF8StringTrait.UTF8StringTraitBuilder<?, ?> builder = certified
                .firstWithCategory(category, UTF8StringTrait.class)
                .<UTF8StringTrait.UTF8StringTraitBuilder<?, ?>>map(UTF8StringTrait::toBuilder)
                .orElseGet(() -> UTF8StringTrait.builder()
                        .traitCategory(category)
                        .traitRegistry(TCGObjectIdentifier.tcgTrRegNone));
        return builder.traitValue(new DERUTF8String(Optional.ofNullable(value).orElse(""))).build();
    }

    /**
     * The chain's certificates, newest first. The newest is the one no other certificate of the chain builds on. If
     * that does not single one out, the latest to start its validity, a delta before the base it updates.
     *
     * @param base   the base or rebase platform credential
     * @param deltas the other certificates of the chain
     * @return the chain, newest first
     * @throws IOException if a platform credential cannot be read
     */
    private static List<PlatformCredential> newestFirst(final PlatformCredential base,
                                                        final Collection<PlatformCredential> deltas)
            throws IOException {
        List<PlatformCredential> chain = new ArrayList<>();
        chain.add(base);
        Optional.ofNullable(deltas).orElse(List.of()).stream()
                .filter(delta -> delta != base)
                .forEach(chain::add);
        chain.sort(Comparator.comparing(PlatformCredential::getBeginValidity)
                .thenComparing(credential -> credential == base ? 0 : 1)
                .reversed());

        List<PlatformCredential> unreferenced = new ArrayList<>();
        for (PlatformCredential candidate : chain) {
            boolean referenced = false;
            for (PlatformCredential other : chain) {
                referenced |= other != candidate && buildsOn(other, candidate);
            }
            if (!referenced) {
                unreferenced.add(candidate);
            }
        }
        if (unreferenced.size() == 1) {
            chain.remove(unreferenced.getFirst());
            chain.addFirst(unreferenced.getFirst());
        }
        return chain;
    }

    /**
     * Whether a certificate builds on another.
     *
     * @param later   the certificate that may build on the other
     * @param earlier the certificate it may build on
     * @return true if it does
     * @throws IOException if a platform credential cannot be read
     */
    private static boolean buildsOn(final PlatformCredential later, final PlatformCredential earlier)
            throws IOException {
        PlatformCertificate earlierCertificate = earlier.getPlatformCertificate();
        boolean listed = later.getPlatformCertificate().previousPlatformCertificateTraits().stream()
                .anyMatch(trait -> earlierCertificate.identifies(trait.getTraitValue()));
        return listed || !later.isPlatformBase()
                && earlier.getSerialNumber().equals(later.getHolderSerialNumber());
    }

    /**
     * The saved component results of the chain's certificates, by component traits; the newest certificate's row
     * wins, so a modified component maps to the delta that last stated it.
     *
     * @param chain      the chain's certificates, newest first
     * @param repository the component result repository
     * @return the component results by trait key
     */
    private static Map<String, ComponentResult> componentResults(final List<PlatformCredential> chain,
                                                                 final ComponentResultRepository repository) {
        Map<String, ComponentResult> rows = new LinkedHashMap<>();
        for (PlatformCredential credential : chain) {
            repository.findByCertificateSerialNumberAndBoardSerialNumber(
                            credential.getSerialNumber().toString(), credential.getPlatformSerial()).stream()
                    .filter(row -> row.getTraitMap() != null)
                    .forEach(row -> rows.putIfAbsent(traitKey(row.getTraitMap()), row));
        }
        return rows;
    }

    /**
     * A key for a component's traits, independent of their order and of a delta's status.
     *
     * @param component the component's traits
     * @return the key
     */
    private static String traitKey(final TraitMap component) {
        return TraitCollection.from(component).stream()
                .filter(trait -> !(trait instanceof StatusTrait))
                .map(PlatformAttributeValidator::encode)
                .sorted()
                .collect(Collectors.joining(","));
    }

    private static String encode(final Trait<?, ?> trait) {
        try {
            return Hex.toHexString(trait.getEncoded(ASN1Encoding.DER));
        } catch (IOException e) {
            throw new UncheckedIOException("A component trait could not be encoded", e);
        }
    }

    private static String describe(final TraitMap component) {
        TraitCollection traits = TraitCollection.from(component);
        String componentClass = traits.firstTrait(ComponentClassTrait.class)
                .map(trait -> Hex.toHexString(trait.getTraitValue().getOctets()).toUpperCase(Locale.ROOT))
                .orElse("?");
        return "class=" + componentClass
                + ", manufacturer=" + traits.firstStringWithCategory(
                        TCGObjectIdentifier.tcgTrCatComponentManufacturer).orElse("?")
                + ", model=" + traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentModel).orElse("?")
                + ", serial=" + traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentSerial)
                .orElse("?");
    }

    private static Optional<HardwareManifestJsonHelper> readManifest(final String paccorOutput) {
        if (StringUtils.isBlank(paccorOutput)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(HardwareManifestJsonHelper.fromJson(paccorOutput));
        } catch (RuntimeException e) {
            log.warn("The device's hardware manifest could not be read", e);
            return Optional.empty();
        }
    }

    /**
     * Whether a value is missing, "Not Specified" or "Unknown".
     *
     * @param value the value
     * @return true if it is null, Not Specified or Unknown, ignoring case and surrounding spaces
     */
    public static boolean isNotSpecifiedOrUnknown(final String value) {
        if (value == null) {
            return true;
        }
        String fieldValue = value.trim().toLowerCase(Locale.ROOT);
        return fieldValue.equals(DeviceInfoEnums.NOT_SPECIFIED.toLowerCase(Locale.ROOT))
                || fieldValue.equals(LC_UNKNOWN);
    }

    /**
     * Whether a value is missing, blank, "Not Specified" or "Unknown".
     *
     * @param value the value
     * @return true if it is null, blank, Not Specified or Unknown, ignoring case
     */
    public static boolean isNullBlankNotSpecifiedOrUnknown(final String value) {
        return value == null || value.isBlank() || isNotSpecifiedOrUnknown(value);
    }
}
