package hirs.attestationca.persist.entity.userdefined.certificate;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERIA5String;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.bouncycastle.asn1.x509.PolicyQualifierId;
import org.bouncycastle.asn1.x509.PolicyQualifierInfo;
import org.bouncycastle.asn1.x509.UserNotice;
import org.bouncycastle.cert.X509CertificateHolder;
import paccor.cert.CertType;
import paccor.cert.PlatformCertificate;
import paccor.cert.SubjectAlternativeNameHelper;
import paccor.normalization.PlatformConfigurationNormalizer;
import paccor.tcg.credential.PlatformConfigurationV3;
import paccor.tcg.credential.OidNames;
import paccor.tcg.credential.PlatformConfiguration;
import paccor.tcg.credential.PlatformConfigurationV2;
import paccor.tcg.credential.TBBSecurityAssertions;
import paccor.tcg.credential.URIReference;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.TCGPlatformSpecification;
import paccor.tcg.credential.TCGSpecificationVersion;
import paccor.tcg.credential.TraitCollection;
import paccor.tcg.credential.TraitMap;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * This class persists Platform credentials by extending the base Certificate class with fields unique to a Platform
 * credential, as defined in the TCG Platform Certificate Profile (versions 1.0, 1.1 and 2.x). The certificate may be an
 * attribute certificate (AC) or, for version 2.x, a public key certificate (PKC).
 */
@Getter
@Setter
@Slf4j
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
public class PlatformCredential extends DeviceAssociatedCertificate {

    /**
     * TCG Trusted Platform Endorsement: the userNotice every TCG Platform Certificate profile requires in its
     * certificate policies.
     */
    public static final String CERTIFICATE_TYPE_2_0 = "TCG Trusted Platform Endorsement";

    /**
     * Chain type of a base platform certificate.
     */
    public static final String CHAIN_TYPE_BASE = "Base";

    /**
     * Chain type of a delta platform certificate.
     */
    public static final String CHAIN_TYPE_DELTA = "Delta";

    /**
     * Chain type of a rebase platform certificate (Platform Certificate Profile 2.x).
     */
    public static final String CHAIN_TYPE_REBASE = "Rebase";

    /**
     * The attributes a platform credential must be able to decode.
     */
    private static final Map<ASN1ObjectIdentifier, Function<Object, ?>> DECODED_ATTRIBUTES = Map.of(
            TCGObjectIdentifier.tcgAtTbbSecurityAssertions, TBBSecurityAssertions::getInstance,
            TCGObjectIdentifier.tcgAtPlatformConfigUri, URIReference::getInstance,
            TCGObjectIdentifier.tcgAtPlatformConfigurationV1, PlatformConfiguration::getInstance,
            TCGObjectIdentifier.tcgAtPlatformConfigurationV2, PlatformConfigurationV2::getInstance);

    private static final int PLATFORM_CONFIGURATION_VERSION_1 = 1;
    private static final int PLATFORM_CONFIGURATION_VERSION_2 = 2;
    private static final int PLATFORM_CONFIGURATION_VERSION_3 = 3;

    // number of extra bytes potentially present in a cert header.
    private static final int PC_CERT_HEADER_BYTE_COUNT = 8;

    @Column
    private String credentialType = null;

    @Column
    private boolean platformBase = false;

    @Column
    private String manufacturer = null;

    @Column
    private String model = null;

    @Column
    private String version = null;

    @Column
    private String platformSerial = null;

    @Column
    private int majorVersion = 0;

    @Column
    private int minorVersion = 0;

    @Column
    private int revisionLevel = 0;

    @Column
    private int tcgCredentialMajorVersion = 0;

    @Column
    private int tcgCredentialMinorVersion = 0;

    @Column
    private int tcgCredentialRevisionLevel = 0;

    @Column
    private String platformClass = null;

    @Column(length = MAX_MESSAGE_LENGTH)
    private String componentFailures = StringUtils.EMPTY;

    @Column(length = MAX_MESSAGE_LENGTH)
    private String componentFailureMessage = StringUtils.EMPTY;

    @Transient
    private EndorsementCredential endorsementCredential = null;

    private String platformChainType = StringUtils.EMPTY;

    private boolean isDeltaChain = false;

    /**
     * The kind of certificate: AC (attribute certificate) or PKC (public key certificate).
     */
    @Column
    private String certKind;

    /**
     * The Platform Certificate Profile family: 1.0, 1.1 or 2.0 (2.x). Null when paccor cannot resolve
     * it.
     */
    @Column
    private String certSpecVersion;

    /**
     * BASE, DELTA or REBASE. Null when paccor cannot resolve it.
     */
    @Column
    private String certType;

    /**
     * Whether the cryptographicAnchors attribute or the Targeting Information extension references EK certificates,
     * besides the holder.
     */
    @Column
    private boolean referencesEndorsementCredentials = false;

    /**
     * Construct a new PlatformCredential given its binary contents.  ParseFields is
     * optionally run.  The input may be DER or PEM, and PEM input may hold several certificates, such as the platform
     * certificate bundled with its CA certificate; paccor chooses the platform certificate.
     *
     * @param certificateBytes the contents of a certificate file
     * @param parseFields      boolean True to parse fields
     * @throws IOException if there is a problem extracting information from the certificate
     */
    public PlatformCredential(final byte[] certificateBytes,
                              final boolean parseFields) throws IOException {
        super(selectPlatformCertificate(certificateBytes));
        if (parseFields) {
            parseFields();
        }
    }

    /**
     * Construct a new PlatformCredential given its binary contents.  The given
     * certificate should represent either an X509 certificate or X509 attribute certificate.
     *
     * @param certificateBytes the contents of a certificate file
     * @throws IOException if there is a problem extracting information from the certificate
     */
    public PlatformCredential(final byte[] certificateBytes) throws IOException {
        this(certificateBytes, true);
    }

    /**
     * Construct a new PlatformCredential by parsing the file at the given path.  The given
     * certificate should represent either an X509 certificate or X509 attribute certificate.
     *
     * @param certificatePath the path on disk to a certificate
     * @throws IOException if there is a problem reading the file
     */
    public PlatformCredential(final Path certificatePath) throws IOException {
        this(readBytes(certificatePath), true);
    }

    /**
     * Parses the bytes as an PC. If parsing fails initially, the optionally present header
     * is removed and tried again. The cert header, if present, contains some certificate length
     * information which isn't needed for parsing.
     *
     * @param certificateBytes the bytes of the PC
     * @return the PC if a valid credential, null otherwise
     */
    public static PlatformCredential parseWithPossibleHeader(final byte[] certificateBytes) {
        PlatformCredential credential = null;

        try {
            // first, attempt parsing as is
            credential = new PlatformCredential(certificateBytes);
        } catch (Exception e) {
            // attempt parsing again after removing extra header bytes.
            if (certificateBytes.length > PC_CERT_HEADER_BYTE_COUNT) {
                log.debug("Attempting parse after removing extra header bytes");
                try {
                    byte[] truncatedBytes = ArrayUtils.subarray(
                            certificateBytes, PC_CERT_HEADER_BYTE_COUNT,
                            certificateBytes.length);
                    credential = new PlatformCredential(truncatedBytes);
                } catch (Exception e1) {
                    log.warn("Failed to parse PC after multiple attempts", e1);
                }
            } else {
                log.warn("EK parsing failed (only one attempt possible)", e);
            }
        }
        return credential;
    }

    /**
     * Get the policy qualifiers (userNotice and cpsURI) from the certificate policies extension.
     *
     * @param extensions the certificate's extensions, possibly null
     * @return map with "userNotice" and "cpsURI". Each is empty when absent.
     */
    public static Map<String, String> getPolicyQualifier(final Extensions extensions) {
        Map<String, String> policyQualifiers = new HashMap<>();
        String userNoticeQualifier = "";
        String cpsURI = "";

        CertificatePolicies certPolicies = extensions == null ? null : CertificatePolicies.fromExtensions(extensions);
        if (certPolicies != null) {
            // Must contain at least one Policy
            for (PolicyInformation policy : certPolicies.getPolicyInformation()) {
                if (policy.getPolicyQualifiers() == null) {
                    continue;
                }
                for (ASN1Encodable pQualifierInfo : policy.getPolicyQualifiers().toArray()) {
                    PolicyQualifierInfo info = PolicyQualifierInfo.getInstance(pQualifierInfo);
                    // Subtract the data based on the OID
                    if (PolicyQualifierId.id_qt_cps.equals(info.getPolicyQualifierId())) {
                        cpsURI = DERIA5String.getInstance(info.getQualifier()).getString();
                    } else if (PolicyQualifierId.id_qt_unotice.equals(info.getPolicyQualifierId())) {
                        userNoticeQualifier = UserNotice.getInstance(info.getQualifier()).getExplicitText().getString();
                    }
                }
            }
        }

        // Add to map
        policyQualifiers.put("userNotice", userNoticeQualifier);
        policyQualifiers.put("cpsURI", cpsURI);

        return policyQualifiers;
    }

    /**
     * Returns the DER encoding of the platform certificate in the input.
     *
     * @param certificateBytes DER or PEM input
     * @return the chosen certificate's DER encoding
     * @throws IOException if the input holds no certificate, or only a public key certificate that is not a
     *                     platform certificate
     */
    private static byte[] selectPlatformCertificate(final byte[] certificateBytes) throws IOException {
        if (certificateBytes == null || certificateBytes.length == 0) {
            throw new IllegalArgumentException("Cannot construct a PlatformCredential from empty input");
        }
        PlatformCertificate certificate = Optional.ofNullable(PlatformCertificate.loadSafe(certificateBytes))
                .orElseThrow(() -> new IOException("No platform certificate found in the input"));
        if (certificate.isAttributeCertificate()) {
            return certificate.getAttributeCertificate().getEncoded();
        }
        if (!PlatformCertificate.carriesPlatformContent(certificate.getPublicKeyCertificate())) {
            throw new IOException("The public key certificate is not a platform certificate: it carries no TCG "
                    + "platform attributes or platform key purpose");
        }
        return certificate.getPublicKeyCertificate().getEncoded();
    }

    /**
     * The platform certificate, read from the stored encoding.
     *
     * @return the platform certificate
     * @throws IOException if the stored encoding is not a platform certificate
     */
    @JsonIgnore
    public PlatformCertificate getPlatformCertificate() throws IOException {
        return Optional.ofNullable(PlatformCertificate.loadSafe(getRawBytes()))
                .orElseThrow(() -> new IOException("Stored platform certificate could not be read"));
    }

    /**
     * Whether this is the public key certificate (PKC) form of a Platform Certificate (profile 2.x), rather than an
     * attribute certificate.
     *
     * @return true for a PKC
     * @throws IOException if the stored certificate cannot be read
     */
    @JsonIgnore
    public boolean isPublicKeyCertificate() throws IOException {
        return getCertificateType() == CertificateType.X509_CERTIFICATE;
    }

    /**
     * Whether this platform certificate references the endorsement credential as its root of trust.
     *
     * @param endorsementCredential the endorsement credential
     * @return true if this certificate is bound to it
     * @throws IOException if either certificate cannot be read
     */
    public boolean isBoundTo(final EndorsementCredential endorsementCredential) throws IOException {
        X509CertificateHolder endorsementCertificate = new X509CertificateHolder(endorsementCredential.getRawBytes());
        PlatformCertificate certificate = getPlatformCertificate();
        return certificate.isAttributeCertificate()
                && certificate.getAttributeCertificate().getHolder().match(endorsementCertificate)
                || EndorsementCredentialReferences.references(certificate, endorsementCertificate);
    }

    /**
     * Gets the serial numbers of the EK certificates this certificate names by serial number.
     * Attribute certificate holder first, then those its cryptographic anchors or Targeting Information reference.
     *
     * @return the serial numbers
     * @throws IOException if the stored certificate cannot be read
     */
    @JsonIgnore
    public List<BigInteger> getEndorsementCredentialSerialNumbers() throws IOException {
        Stream<BigInteger> holder = isPublicKeyCertificate()
                ? Stream.empty()
                : Stream.ofNullable(getHolderSerialNumber());
        return Stream.concat(holder, EndorsementCredentialReferences.serialNumbers(getPlatformCertificate()).stream())
                .distinct().toList();
    }

    /**
     * Parses the Platform Certificate fields.
     */
    private void parseFields() throws IOException {
        PlatformCertificate certificate = getPlatformCertificate();
        credentialType = getPolicyQualifier(certificate.extractExtensions()).get("userNotice");
        if (!CERTIFICATE_TYPE_2_0.equals(credentialType)) {
            throw new IOException("Invalid Attribute Credential Type: " + credentialType);
        }
        this.certKind = certificate.certKind().name();
        this.certSpecVersion = Optional.ofNullable(certificate.resolvedSpecVersion()).map(Object::toString)
                .orElse(null);
        this.certType = Optional.ofNullable(certificate.getCertType()).map(Enum::name).orElse(null);
        this.referencesEndorsementCredentials = EndorsementCredentialReferences.present(certificate);

        // Platform identity, from the subject alternative name
        TraitCollection platformTraits = TraitCollection.from(SubjectAlternativeNameHelper.extractPlatformTraits(
                certificate.subjectAlternativeNames(), certificate.resolvedSpecVersion()));
        this.manufacturer = platformTraits.firstStringWithCategory(
                TCGObjectIdentifier.tcgTrCatPlatformManufacturer).orElse(null);
        this.model = platformTraits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatPlatformModel).orElse(null);
        this.version = platformTraits.firstStringWithCategory(
                TCGObjectIdentifier.tcgTrCatPlatformVersion).orElse(null);
        this.platformSerial = platformTraits.firstStringWithCategory(
                TCGObjectIdentifier.tcgTrCatPlatformSerial).orElse(null);

        // TCG Platform Specification
        Optional.ofNullable(certificate.platformSpecification()).ifPresent(this::setPlatformSpecification);

        // TCG Credential Specification
        Optional.ofNullable(certificate.declaredSpecification()).ifPresent(this::setCredentialSpecification);

        // Base, delta or rebase
        Optional.ofNullable(certificate.getCertType()).ifPresent(this::setChainType);

        for (Map.Entry<ASN1ObjectIdentifier, Function<Object, ?>> attribute : DECODED_ATTRIBUTES.entrySet()) {
            Optional<String> failure = certificate.attributeDecodeFailure(attribute.getKey(), attribute.getValue());
            if (failure.isPresent()) {
                throw new IOException("The " + OidNames.describe(attribute.getKey())
                        + " attribute could not be read: " + failure.get());
            }
        }
    }

    private void setPlatformSpecification(final TCGPlatformSpecification specification) {
        TCGSpecificationVersion specVersion = specification.getVersion();
        this.majorVersion = specVersion.getMajorVersion().intValueExact();
        this.minorVersion = specVersion.getMinorVersion().intValueExact();
        this.revisionLevel = specVersion.getRevision().intValueExact();
        this.platformClass = specification.getPlatformClass().toString();
    }

    private void setCredentialSpecification(final TCGSpecificationVersion specification) {
        this.tcgCredentialMajorVersion = specification.getMajorVersion().intValueExact();
        this.tcgCredentialMinorVersion = specification.getMinorVersion().intValueExact();
        this.tcgCredentialRevisionLevel = specification.getRevision().intValueExact();
    }

    private void setChainType(final CertType certType) {
        this.isDeltaChain = true;
        switch (certType) {
            case DELTA -> {
                this.platformBase = false;
                this.platformChainType = CHAIN_TYPE_DELTA;
            }
            case REBASE -> {
                // A rebase states the whole platform configuration again and starts a new chain, as a base does.
                this.platformBase = true;
                this.platformChainType = CHAIN_TYPE_REBASE;
            }
            default -> {
                this.platformBase = true;
                this.platformChainType = CHAIN_TYPE_BASE;
            }
        }
    }

    /**
     * Retrieves the x509 encoding version.
     *
     * @return the encoded certificate version.
     */
    @Override
    public int getX509CredentialVersion() {
        try {
            PlatformCertificate certificate = getPlatformCertificate();
            return certificate.isAttributeCertificate()
                    ? certificate.getAttributeCertificate().toASN1Structure().getAcinfo().getVersion()
                    .getValue().intValue()
                    : certificate.getPublicKeyCertificate().toASN1Structure().getVersion().getValue().intValue();
        } catch (IOException ex) {
            log.warn("X509 Credential Version not found.");
            log.error("Unable to parse platform credential", ex);
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Retrieves the cPSuri from the Certificate Policies.
     *
     * @return cPSuri from the CertificatePolicies.
     * @throws IOException when reading the certificate.
     */
    public String getCPSuri() throws IOException {
        Map<String, String> policyQualifier = getPolicyQualifier(getPlatformCertificate().extractExtensions());
        if (policyQualifier.get("cpsURI") != null && !policyQualifier.get("cpsURI").isEmpty()) {
            return policyQualifier.get("cpsURI");
        }

        return null;
    }

    /**
     * The certificate's platform components as canonical traits (paccor's PlatformConfigurationV3 form), whatever
     * platform configuration version the certificate uses.
     *
     * @return the components, in certificate order
     * @throws IOException if the stored certificate cannot be read
     */
    @JsonIgnore
    public List<TraitMap> getPlatformComponents() throws IOException {
        PlatformConfigurationV3 configuration = getPlatformCertificate().canonicalizedPlatformConfigurationV3();
        return configuration == null ? List.of()
                : PlatformConfigurationNormalizer.componentsForValidation(configuration);
    }

    /**
     * The platform configuration version the certificate uses: 1 (platformConfiguration), 2 (platformConfiguration-v2)
     * or 3 (platformConfiguration-v3).
     *
     * @return the version; 0 if the certificate has no platform configuration
     * @throws IOException if the stored certificate cannot be read
     */
    @JsonIgnore
    public int getPlatformConfigurationVersion() throws IOException {
        PlatformCertificate certificate = getPlatformCertificate();
        if (certificate.hasAttribute(TCGObjectIdentifier.tcgAtPlatformConfigurationV3)) {
            return PLATFORM_CONFIGURATION_VERSION_3;
        }
        if (certificate.hasAttribute(TCGObjectIdentifier.tcgAtPlatformConfigurationV2)) {
            return PLATFORM_CONFIGURATION_VERSION_2;
        }
        return certificate.hasAttribute(TCGObjectIdentifier.tcgAtPlatformConfigurationV1)
                ? PLATFORM_CONFIGURATION_VERSION_1 : 0;
    }
}
