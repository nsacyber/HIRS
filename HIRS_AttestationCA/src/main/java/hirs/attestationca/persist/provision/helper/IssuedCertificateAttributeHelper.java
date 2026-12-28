package hirs.attestationca.persist.provision.helper;

import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.DEROctetString;
import org.bouncycastle.asn1.DERPrintableString;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.DERUTF8String;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.AuthorityKeyIdentifier;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.OtherName;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.bouncycastle.asn1.x509.SubjectKeyIdentifier;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Builds the fields of the certificates for a device's attestation key (a LAK certificate) and its LDevID key.
 */
@Slf4j
public final class IssuedCertificateAttributeHelper {

    /**
     * id-on-hardwareModuleName (RFC 4108)
     * the TPM's type and serial number
     */
    public static final ASN1ObjectIdentifier HARDWARE_MODULE_NAME = new ASN1ObjectIdentifier("1.3.6.1.5.5.7.8.4");

    /**
     * id-on-permanentIdentifier (RFC 4043)
     * an identifier that correlates certificates issued to the same TPM
     */
    public static final ASN1ObjectIdentifier PERMANENT_IDENTIFIER = new ASN1ObjectIdentifier("1.3.6.1.5.5.7.8.3");

    /**
     * The TCG hwType of TPM 2.0.
     */
    public static final ASN1ObjectIdentifier HW_TYPE_TPM_2_0 = new ASN1ObjectIdentifier("2.23.133.1.2");

    /**
     * tcg-on-ekPermIdSha256
     * the assigner of a permanent identifier made with SHA-256
     */
    public static final ASN1ObjectIdentifier EK_PERM_ID_SHA256 = new ASN1ObjectIdentifier("2.23.133.12.1");

    /**
     * tcg-cap-verifiedTPMResidency
     * the CA proved with TCG methods that the key is resident in the device's TPM
     */
    public static final ASN1ObjectIdentifier VERIFIED_TPM_RESIDENCY = new ASN1ObjectIdentifier("2.23.133.11.1.1");

    /**
     * tcg-cap-verifiedTPMFixed
     * the CA verified that the key's fixedTPM attribute is set
     */
    public static final ASN1ObjectIdentifier VERIFIED_TPM_FIXED = new ASN1ObjectIdentifier("2.23.133.11.1.2");

    /**
     * tcg-cap-verifiedTPMRestricted
     * the CA verified that the key's fixedTPM and restricted attributes are set
     */
    public static final ASN1ObjectIdentifier VERIFIED_TPM_RESTRICTED = new ASN1ObjectIdentifier("2.23.133.11.1.3");

    /**
     * tcg-kp-AIKCertificate
     * the extended key usage of an attestation key certificate.
     */
    public static final ASN1ObjectIdentifier TCG_KP_AIK_CERTIFICATE = new ASN1ObjectIdentifier("2.23.133.8.3");

    private static final String TPM_MANUFACTURER_PREFIX = "id:";

    private static final int HEX_RADIX = 16;

    private static final int ASCII_DELETE = 0x7F;

    private IssuedCertificateAttributeHelper() {
        // do not construct publicly
    }

    /**
     * Builds the AKI extension that will be stored in the generated Attestation Issued Certificate.
     *
     * @param acaCertificate ACA certificate to pull SKI from, that will be used to build matching AKI.
     * @return the AKI extension, or null if the ACA certificate has no SKI
     * @throws IOException on bad get instance for SKI.
     */
    public static Extension buildAuthorityKeyIdentifier(
            final X509Certificate acaCertificate) throws IOException {
        if (acaCertificate == null) {
            return null;
        }
        byte[] extValue = acaCertificate
                .getExtensionValue(Extension.subjectKeyIdentifier.getId());

        if (extValue == null) {
            return null;
        }

        byte[] authExtension = ASN1OctetString.getInstance(extValue).getOctets();
        SubjectKeyIdentifier ski = SubjectKeyIdentifier.getInstance(authExtension);

        AuthorityKeyIdentifier aki = new AuthorityKeyIdentifier(ski.getKeyIdentifier());

        return new Extension(Extension.authorityKeyIdentifier, false, aki.getEncoded());
    }

    /**
     * The subject of an issued certificate: the platform manufacturer (O), model (CN) and serial number
     * (serialNumber) from the platform certificate, as section 6.6.1 recommends. A base certificate is preferred to a
     * delta. The subject is empty when no platform certificate has these fields.
     *
     * @param platformCredentials the device's platform certificates. Can be null or empty.
     * @return the subject. Can be empty.
     */
    public static X500Name buildSubject(final Collection<PlatformCredential> platformCredentials) {
        X500NameBuilder builder = new X500NameBuilder(BCStyle.INSTANCE);
        Optional<PlatformCredential> platform = Optional.ofNullable(platformCredentials).stream()
                .flatMap(Collection::stream)
                .filter(credential -> credential != null)
                .sorted((first, second) -> Boolean.compare(second.isPlatformBase(), first.isPlatformBase()))
                .findFirst();
        platform.map(PlatformCredential::getManufacturer).filter(StringUtils::isNotBlank)
                .ifPresent(manufacturer -> builder.addRDN(BCStyle.O, manufacturer));
        platform.map(PlatformCredential::getModel).filter(StringUtils::isNotBlank)
                .ifPresent(model -> builder.addRDN(BCStyle.CN, model));
        platform.map(PlatformCredential::getPlatformSerial).filter(StringUtils::isNotBlank)
                .ifPresent(serial -> {
                    // X520SerialNumber is a PrintableString
                    if (DERPrintableString.isPrintableString(serial)) {
                        builder.addRDN(BCStyle.SERIALNUMBER, new DERPrintableString(serial));
                    } else {
                        log.warn("The platform serial number is not a PrintableString; it is left out of the subject.");
                    }
                });
        return builder.build();
    }

    /**
     * The subjectAltName of an issued certificate.
     *
     * @param endorsementCredential the TPM's EK certificate
     * @param ekPublicKey           the TPM's EK public key
     * @return the subject alternative names
     */
    public static GeneralNames buildSubjectAlternativeName(final EndorsementCredential endorsementCredential,
                                                           final PublicKey ekPublicKey) {
        List<GeneralName> names = new ArrayList<>();
        names.add(new GeneralName(GeneralName.otherName, new OtherName(HARDWARE_MODULE_NAME,
                new DERSequence(new ASN1Encodable[] {
                        HW_TYPE_TPM_2_0, new DEROctetString(hwSerialNum(endorsementCredential, ekPublicKey))}))));
        ekCertificateDigest(endorsementCredential).ifPresent(digest -> names.add(new GeneralName(
                GeneralName.otherName, new OtherName(PERMANENT_IDENTIFIER, new DERSequence(new ASN1Encodable[] {
                        new DERUTF8String(digest), EK_PERM_ID_SHA256})))));
        return new GeneralNames(names.toArray(GeneralName[]::new));
    }

    /**
     * The certificate policies of a LAK certificate.
     *
     * @return the certificate policies
     */
    public static CertificatePolicies buildAttestationKeyPolicies() {
        return new CertificatePolicies(new PolicyInformation[] {
                new PolicyInformation(VERIFIED_TPM_RESIDENCY), new PolicyInformation(VERIFIED_TPM_RESTRICTED)});
    }

    /**
     * The certificate policies of an LDevID certificate.
     *
     * @return the certificate policies
     */
    public static CertificatePolicies buildDeviceIdentityKeyPolicies() {
        return new CertificatePolicies(new PolicyInformation[] {
                new PolicyInformation(VERIFIED_TPM_RESIDENCY), new PolicyInformation(VERIFIED_TPM_FIXED)});
    }

    /**
     * The hwSerialNum of the TPM's hardwareModuleName (section 8.1).
     *
     * @param endorsementCredential the TPM's EK certificate
     * @param ekPublicKey           the TPM's EK public key
     * @return the hwSerialNum octets
     */
    static byte[] hwSerialNum(final EndorsementCredential endorsementCredential, final PublicKey ekPublicKey) {
        Optional<String> fromCertificate = Optional.ofNullable(endorsementCredential)
                .flatMap(credential -> vendorId(credential.getManufacturer())
                        .flatMap(vendor -> authorityKeyIdentifier(credential)
                                .map(aki -> String.join(":", vendor, aki, hex(credential.getSerialNumber())))));
        if (fromCertificate.isPresent()) {
            return fromCertificate.get().getBytes(StandardCharsets.US_ASCII);
        }
        if (endorsementCredential != null) {
            log.info("The EK certificate does not state both the TPM manufacturer and an authority key identifier; "
                    + "the hardwareModuleName uses the digest of the EK public key.");
        }
        return sha256(ekPublicKey.getEncoded());
    }

    /**
     * The TCG vendor ID of a tcg-at-tpmManufacturer value. Example: "id:53544D20".
     *
     * @param manufacturer the EK certificate's TPM manufacturer
     * @return the vendor ID
     */
    static Optional<String> vendorId(final String manufacturer) {
        return Optional.ofNullable(manufacturer)
                .map(String::trim)
                .filter(value -> value.regionMatches(true, 0, TPM_MANUFACTURER_PREFIX, 0,
                        TPM_MANUFACTURER_PREFIX.length()))
                .map(value -> value.substring(TPM_MANUFACTURER_PREFIX.length()))
                .filter(hex -> hex.length() % 2 == 0 && hex.matches("[0-9A-Fa-f]+"))
                .map(hex -> new String(HexFormat.of().parseHex(hex), StandardCharsets.US_ASCII))
                .map(text -> text.replace("\0", "").stripTrailing().toUpperCase(Locale.ROOT))
                .filter(text -> !text.isEmpty() && text.chars().allMatch(c -> c > ' ' && c < ASCII_DELETE));
    }

    private static Optional<String> authorityKeyIdentifier(final EndorsementCredential endorsementCredential) {
        try {
            return Optional.ofNullable(endorsementCredential.getX509Certificate()
                            .getExtensionValue(Extension.authorityKeyIdentifier.getId()))
                    .map(value -> AuthorityKeyIdentifier.getInstance(ASN1OctetString.getInstance(value).getOctets()))
                    .map(AuthorityKeyIdentifier::getKeyIdentifierObject)
                    .map(id -> HexFormat.of().withUpperCase().formatHex(id.getOctets()));
        } catch (IOException e) {
            log.warn("The EK certificate could not be read for its authority key identifier", e);
            return Optional.empty();
        }
    }

    private static Optional<String> ekCertificateDigest(final EndorsementCredential endorsementCredential) {
        try {
            return endorsementCredential == null ? Optional.empty()
                    : Optional.of(HexFormat.of().withUpperCase().formatHex(
                            sha256(endorsementCredential.getX509Certificate().getEncoded())));
        } catch (IOException | CertificateEncodingException e) {
            log.warn("The EK certificate could not be encoded for the permanent identifier", e);
            return Optional.empty();
        }
    }

    private static byte[] sha256(final byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * The serial number of an EK certificate in upper-case hexadecimal.
     *
     * @param serialNumber the serial number
     * @return the hexadecimal text
     */
    static String hex(final BigInteger serialNumber) {
        return serialNumber.toString(HEX_RADIX).toUpperCase(Locale.ROOT);
    }
}
