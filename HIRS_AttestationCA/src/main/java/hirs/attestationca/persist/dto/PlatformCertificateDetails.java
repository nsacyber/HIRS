package hirs.attestationca.persist.dto;

import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.IssuerSerial;
import paccor.cert.CertKind;
import paccor.cert.CertType;
import paccor.cert.PlatformCertificate;
import paccor.crypto.HashAlgorithm;
import paccor.model.PlatformCertificateInformationModel;
import paccor.normalization.HexNormalizer;
import paccor.tcg.credential.ASN1EnumBase;
import paccor.tcg.credential.ASN1Utils;
import paccor.tcg.credential.CertificateIdentifier;
import paccor.tcg.credential.CertificateIdentifierTrait;
import paccor.tcg.credential.CommonCriteriaMeasures;
import paccor.tcg.credential.CommonCriteriaTrait;
import paccor.tcg.credential.FIPSLevel;
import paccor.tcg.credential.FIPSLevelTrait;
import paccor.tcg.credential.ISO9000Trait;
import paccor.tcg.credential.OidNames;
import paccor.tcg.credential.PlatformConfiguration;
import paccor.tcg.credential.PlatformConfigurationV2;
import paccor.tcg.credential.PlatformConfigurationV3;
import paccor.tcg.credential.PlatformPropertiesV2;
import paccor.tcg.credential.RTMTrait;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.Trait;
import paccor.tcg.credential.TraitCollection;
import paccor.tcg.credential.TraitMap;
import paccor.tcg.credential.URIReference;
import paccor.validator.ComponentValidator;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What the certificate details page shows of a platform certificate. The certificate kind, chain type and profile,
 * platform identity, TBB security assertions (version 1.x or the version 2.0 traits),
 * platform properties and configuration URIs, the previous certificates it builds on, and the version 2.0 trait
 * attributes (cryptographic anchors, platform ownership, manufacturing assertions).
 *
 * @param certificateKind          attribute certificate or public key certificate
 * @param chainType                Base, Delta or Rebase
 * @param profileVersion           the Platform Certificate Profile the certificate follows, such as 1.1 or 2.0
 * @param credentialSpecification  the declared TCG credential specification version, if any
 * @param platformSpecification    the TCG platform specification version, if any
 * @param platformIdentity         the platform identifiers (manufacturer, model, version, serial, manufacturer ID)
 * @param tbbSecurityAssertions    the TBB security assertions, if any
 * @param platformProperties       the platform properties, from any platform configuration version
 * @param platformConfigurationUri the platform configuration URI, if any
 * @param componentIdentifiersUri  the component identifiers URI of a version 2 platform configuration, if any
 * @param platformPropertiesUri    the platform properties URI of a version 1 or 2 platform configuration, if any
 * @param previousCertificates     the certificates this one builds on
 * @param cryptographicAnchors     the cryptographic anchors traits
 * @param platformOwnership        the platform ownership traits
 * @param manufacturingAssertions  the manufacturing assertions traits
 */
public record PlatformCertificateDetails(
        String certificateKind,
        String chainType,
        String profileVersion,
        String credentialSpecification,
        String platformSpecification,
        List<TraitRow> platformIdentity,
        TbbAssertions tbbSecurityAssertions,
        List<PropertyRow> platformProperties,
        UriRow platformConfigurationUri,
        UriRow componentIdentifiersUri,
        UriRow platformPropertiesUri,
        List<CertificateLink> previousCertificates,
        List<TraitRow> cryptographicAnchors,
        List<TraitRow> platformOwnership,
        List<TraitRow> manufacturingAssertions) {

    private static final Set<Class<?>> STRUCTURED_TBB_TRAITS =
            Set.of(CommonCriteriaTrait.class, FIPSLevelTrait.class, RTMTrait.class, ISO9000Trait.class);

    private static final String HEX_PAIR = "(?<=..)(..)";

    private static final int HEX_RADIX = 16;

    /**
     * Reads the details of a platform certificate.
     *
     * @param credential           the platform certificate
     * @param platformCertificates the platform certificates of the same platform, where the previous certificates are
     *                             looked for
     * @return the details
     * @throws IOException if the certificate cannot be read
     */
    public static PlatformCertificateDetails of(final PlatformCredential credential,
                                                final Collection<PlatformCredential> platformCertificates)
            throws IOException {
        PlatformCertificate certificate = credential.getPlatformCertificate();
        PlatformCertificateInformationModel model = PlatformCertificateInformationModel.from(certificate);
        PlatformConfigurationV3 configuration = certificate.canonicalizedPlatformConfigurationV3();
        Optional<PlatformConfigurationV2> configurationV2 = Optional.ofNullable(certificate.platformConfigurationV2());
        Optional<PlatformConfiguration> configurationV1 = Optional.ofNullable(certificate.platformConfigurationV1());

        return new PlatformCertificateDetails(
                certificate.certKind() == CertKind.PKC ? "Public key certificate" : "Attribute certificate",
                credential.getPlatformChainType(),
                Optional.ofNullable(certificate.resolvedSpecVersion()).map(Object::toString).orElse(null),
                Optional.ofNullable(model.getTcgCredentialSpecification()).map(spec -> spec.describe()).orElse(null),
                Optional.ofNullable(model.getTcgPlatformSpecification())
                        .map(spec -> spec.getVersion().describe()).orElse(null),
                traitRows(model.getPlatformTraits()),
                tbbAssertions(model),
                Optional.ofNullable(configuration)
                        .map(PlatformConfigurationV3::getPlatformProperties)
                        .orElse(List.of()).stream()
                        .map(PlatformCertificateDetails::propertyRow)
                        .toList(),
                uriRow(certificate.platformConfigUri()),
                uriRow(configurationV2.map(PlatformConfigurationV2::getComponentIdentifiersUri).orElse(null)),
                uriRow(configurationV2.map(PlatformConfigurationV2::getPlatformPropertiesUri)
                        .or(() -> configurationV1.map(PlatformConfiguration::getPlatformPropertiesUri))
                        .orElse(null)),
                previousCertificates(credential, certificate, platformCertificates),
                traitRows(model.getCryptographicAnchors()),
                traitRows(model.getPlatformOwnership()),
                traitRows(model.getManufacturingAssertions()));
    }

    /**
     * One row per trait of a platform certificate component.
     *
     * @param component the component
     * @return the rows; empty for a component saved without traits
     */
    public static List<TraitRow> componentTraitRows(final ComponentResult component) {
        return traitRows(component.getTraitMap());
    }

    /**
     * One row per trait: its category and registry by name, and its value as text.
     *
     * @param traits the traits, possibly null
     * @return the rows; empty for none
     */
    public static List<TraitRow> traitRows(final TraitMap traits) {
        return Optional.ofNullable(traits).map(TraitCollection::from).orElseGet(TraitCollection::empty).stream()
                .map(trait -> new TraitRow(oidLabel(trait.getTraitCategory(), "tcgTrCat"), displayValue(trait),
                        oidLabel(trait.getTraitRegistry(), "tcgTrReg", "tcgRegistry")))
                .toList();
    }

    /**
     * A trait shown as a row.
     *
     * @param name     the trait category, by name
     * @param value    the trait value as text
     * @param registry the registry the value is from, by name; empty for none
     */
    public record TraitRow(String name, String value, String registry) {
    }

    /**
     * A platform property.
     *
     * @param name   the property name
     * @param value  the property value
     * @param status its status in a delta certificate (added, modified, removed); null in a base
     */
    public record PropertyRow(String name, String value, String status) {
    }

    /**
     * A URI reference.
     *
     * @param uri           the URI
     * @param hashAlgorithm the hash algorithm of the referenced content, if given
     * @param hashValue     the hash of the referenced content in hex, if given
     */
    public record UriRow(String uri, String hashAlgorithm, String hashValue) {
    }

    /**
     * A previous platform certificate this certificate builds on.
     *
     * @param type       Base, Delta, Rebase, or Platform certificate when the reference does not say
     * @param identifier how the certificate is referenced: issuer and serial number, or the hash of its signature
     * @param id         the referenced certificate in the ACA
     */
    public record CertificateLink(String type, String identifier, UUID id) {
    }

    /**
     * The TBB security assertions, from either the version 1.x attribute or the version 2.0 traits.
     *
     * @param version          the version
     * @param rtmType          the root of trust for measurement type, if stated
     * @param commonCriteria   the Common Criteria measures, if stated
     * @param fips             the FIPS level, if stated
     * @param iso9000Certified whether ISO 9000 certification is asserted
     * @param iso9000Uri       the ISO 9000 certification URI, if stated
     * @param otherTraits      the version 2.0 traits shown above as fields left out, such as firmware capabilities
     */
    public record TbbAssertions(String version, String rtmType, CommonCriteria commonCriteria, Fips fips,
                                boolean iso9000Certified, String iso9000Uri, List<TraitRow> otherTraits) {
    }

    /**
     * Common Criteria measures.
     *
     * @param version            the Common Criteria version
     * @param assuranceLevel     the evaluation assurance level
     * @param evaluationStatus   the evaluation status
     * @param plus               whether the evaluation is "plus"
     * @param strengthOfFunction the strength of function, if stated
     * @param profileOid         the protection profile OID, if stated
     * @param profileUri         the protection profile URI, if stated
     * @param targetOid          the security target OID, if stated
     * @param targetUri          the security target URI, if stated
     */
    public record CommonCriteria(String version, String assuranceLevel, String evaluationStatus, boolean plus,
                                 String strengthOfFunction, String profileOid, UriRow profileUri, String targetOid,
                                 UriRow targetUri) {
    }

    /**
     * A FIPS level.
     *
     * @param version the FIPS version
     * @param level   the security level
     * @param plus    whether the level is "plus"
     */
    public record Fips(String version, String level, boolean plus) {
    }

    private static TbbAssertions tbbAssertions(final PlatformCertificateInformationModel model) {
        return Optional.ofNullable(model.getTbbSecurityAssertions()).map(tbb -> new TbbAssertions(
                        tbb.getVersion()
                                .map(version -> version.getValue().add(BigInteger.ONE).toString())
                                .orElse(null),
                        tbb.getRtmType().map(PlatformCertificateDetails::enumText).orElse(null),
                        tbb.getCcInfo().map(PlatformCertificateDetails::commonCriteria).orElse(null),
                        tbb.getFipsLevel().map(PlatformCertificateDetails::fips).orElse(null),
                        tbb.getIso9000Certified().isTrue(),
                        tbb.getIso9000Uri().map(uri -> uri.getString()).orElse(null),
                        traitRows(TraitMap.fromTraits(TraitCollection.from(tbb.getTraits()).stream()
                                .filter(trait -> !STRUCTURED_TBB_TRAITS.contains(trait.getClass()))
                                .toList()))))
                .orElse(null);
    }

    static CommonCriteria commonCriteria(final CommonCriteriaMeasures measures) {
        return new CommonCriteria(
                stringOf(measures.getVersion()),
                enumText(measures.getAssuranceLevel()),
                enumText(measures.getEvaluationStatus()),
                measures.getPlus() != null && measures.getPlus().isTrue(),
                enumText(measures.getStrengthOfFunction()),
                Optional.ofNullable(measures.getProfileOid()).map(ASN1ObjectIdentifier::getId).orElse(null),
                uriRow(measures.getProfileUri()),
                Optional.ofNullable(measures.getTargetOid()).map(ASN1ObjectIdentifier::getId).orElse(null),
                uriRow(measures.getTargetUri()));
    }

    static Fips fips(final FIPSLevel level) {
        return new Fips(stringOf(level.getVersion()), enumText(level.getLevel()),
                level.getPlus() != null && level.getPlus().isTrue());
    }

    private static PropertyRow propertyRow(final PlatformPropertiesV2 property) {
        return new PropertyRow(stringOf(property.getPropertyName()), stringOf(property.getPropertyValue()),
                enumText(property.getStatus()));
    }

    private static UriRow uriRow(final URIReference reference) {
        return Optional.ofNullable(reference)
                .filter(uri -> uri.getUniformResourceIdentifier() != null)
                .map(uri -> new UriRow(uri.getUniformResourceIdentifier().getString(),
                        Optional.ofNullable(uri.getHashAlgorithm()).map(PlatformCertificateDetails::hashName)
                                .orElse(null),
                        Optional.ofNullable(uri.getHashValue())
                                .map(hash -> HexNormalizer.toHexString(hash.getBytes())).orElse(null)))
                .orElse(null);
    }

    /**
     * The certificates this one builds on: those its previous platform certificates attribute lists, or, for a
     * Platform Certificate 1.1 delta, the certificate its holder names.
     *
     * @param credential           the platform certificate
     * @param certificate          paccor's reading of it
     * @param platformCertificates the platform certificates of the same platform
     * @return the previous certificates, linked to those found
     * @throws IOException if a certificate cannot be read
     */
    private static List<CertificateLink> previousCertificates(final PlatformCredential credential,
                                                              final PlatformCertificate certificate,
                                                              final Collection<PlatformCredential> platformCertificates)
            throws IOException {
        List<PlatformCredential> others = Optional.ofNullable(platformCertificates).orElse(List.of()).stream()
                .filter(other -> other != credential)
                .filter(other -> other.getId() == null || !other.getId().equals(credential.getId()))
                .toList();
        List<CertificateLink> links = new ArrayList<>();
        for (CertificateIdentifierTrait trait : certificate.previousPlatformCertificateTraits()) {
            UUID id = null;
            for (PlatformCredential other : others) {
                if (other.getPlatformCertificate().identifies(trait.getTraitValue())) {
                    id = other.getId();
                    break;
                }
            }
            links.add(new CertificateLink(
                    ComponentValidator.certTypeOf(trait).map(PlatformCertificateDetails::chainType)
                            .orElse("Platform certificate"),
                    describe(trait.getTraitValue()), id));
        }
        if (links.isEmpty() && !credential.isPlatformBase() && !credential.isPublicKeyCertificate()) {
            Optional<PlatformCredential> holder = others.stream()
                    .filter(other -> other.getSerialNumber().equals(credential.getHolderSerialNumber()))
                    .findFirst();
            links.add(new CertificateLink(
                    holder.map(PlatformCredential::getPlatformChainType).orElse("Platform certificate"),
                    "issuer " + credential.getHolderIssuer() + ", serial "
                            + serialText(credential.getHolderSerialNumber()),
                    holder.map(PlatformCredential::getId).orElse(null)));
        }
        return links;
    }

    private static String chainType(final CertType type) {
        return switch (type) {
            case DELTA -> PlatformCredential.CHAIN_TYPE_DELTA;
            case REBASE -> PlatformCredential.CHAIN_TYPE_REBASE;
            default -> PlatformCredential.CHAIN_TYPE_BASE;
        };
    }

    private static String describe(final CertificateIdentifier identifier) {
        List<String> parts = new ArrayList<>();
        Optional.ofNullable(identifier.getGenericCertIdentifier()).ifPresent(issuerSerial ->
                parts.add(describe(issuerSerial)));
        Optional.ofNullable(identifier.getHashedCertIdentifier()).ifPresent(hashed ->
                parts.add(hashName(hashed.getHashAlgorithm()) + " of the signature "
                        + HexNormalizer.toHexString(hashed.getHashOverSignatureValue().getOctets())));
        return String.join("; ", parts);
    }

    private static String describe(final IssuerSerial issuerSerial) {
        String issuer = Optional.ofNullable(issuerSerial.getIssuer())
                .map(names -> Arrays.stream(names.getNames()).map(GeneralName::getName).map(Object::toString)
                        .collect(Collectors.joining(", ")))
                .orElse("?");
        return "issuer " + issuer + ", serial " + serialText(issuerSerial.getSerial().getValue());
    }

    /**
     * A serial number as colon-separated hex octets, such as 70:08:18.
     *
     * @param serial the serial number
     * @return the text; "?" for null
     */
    public static String serialText(final BigInteger serial) {
        return Optional.ofNullable(serial)
                .map(value -> value.toString(HEX_RADIX))
                .map(hex -> hex.length() % 2 == 0 ? hex : "0" + hex)
                .map(hex -> hex.replaceAll(HEX_PAIR, ":$1"))
                .orElse("?");
    }

    static String hashName(final AlgorithmIdentifier algorithm) {
        return HashAlgorithm.fromOid(algorithm.getAlgorithm()).map(HashAlgorithm::getJcaName)
                .orElseGet(() -> OidNames.describe(algorithm.getAlgorithm()));
    }

    private static String displayValue(final Trait<?, ?> trait) {
        return switch (trait.getTraitValue()) {
            case CertificateIdentifier identifier -> describe(identifier);
            case URIReference reference -> reference.getUniformResourceIdentifier().getString();
            case ASN1EnumBase<?> enumerated -> enumText(enumerated);
            case null -> "";
            default -> ASN1Utils.toDisplayString(trait.getTraitValue());
        };
    }

    /**
     * An OID's name for display, without a naming prefix and split into words, such as "Component Manufacturer" for
     * tcgTrCatComponentManufacturer; empty for null or the "none" registry, and the dotted OID when it has no name.
     */
    private static String oidLabel(final ASN1ObjectIdentifier oid, final String... prefixes) {
        if (oid == null || TCGObjectIdentifier.tcgTrRegNone.equals(oid)) {
            return "";
        }
        return OidNames.name(oid)
                .map(name -> Arrays.stream(prefixes).filter(name::startsWith).findFirst()
                        .map(prefix -> name.substring(prefix.length())).orElse(name))
                .map(PlatformCertificateDetails::words)
                .orElse(oid.getId());
    }

    static String enumText(final ASN1EnumBase<?> value) {
        return Optional.ofNullable(value).map(ASN1EnumBase::getEnum).map(Enum::name)
                .map(name -> words(name).toLowerCase(Locale.ROOT))
                .orElse(null);
    }

    private static String words(final String camelCase) {
        return camelCase.replaceAll("(?<=[a-z])(?=[A-Z0-9])|(?<=[0-9])(?=[A-Za-z])", " ");
    }

    private static String stringOf(final ASN1String value) {
        return value == null ? null : value.getString();
    }
}
