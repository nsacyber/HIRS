package hirs.attestationca.persist.provision.helper;

import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.OtherName;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@see IssuedCertificateAttributeHelper}.
 */
public class IssuedCertificateAttributeHelperTest {

    private static final String NUC1_EC = "/certificates/nuc-1/tpmcert.pem";

    private static final String CI_EC = "/hirs/validation/ci_profiles/ek_cert.der";

    private static final String PLATFORM_CERT = "/validation/platform_credentials/plat_cert1.pem";

    /**
     * Tests that the subject carries the platform certificate's manufacturer, model and serial number.
     *
     * @throws Exception an error occurs
     */
    @Test
    public void subjectComesFromThePlatformCertificate() throws Exception {
        PlatformCredential platform = new PlatformCredential(path(PLATFORM_CERT));

        X500Name subject = IssuedCertificateAttributeHelper.buildSubject(List.of(platform));

        assertEquals(platform.getManufacturer(), value(subject, BCStyle.O));
        assertEquals(platform.getModel(), value(subject, BCStyle.CN));
        assertEquals(platform.getPlatformSerial(), value(subject, BCStyle.SERIALNUMBER));
    }

    /**
     * Tests the subject from the CI laptop's Platform Certificate 1.1.
     *
     * @throws Exception an error occurs
     */
    @Test
    public void subjectFromTheCiLaptopPlatformCertificate() throws Exception {
        X500Name subject = IssuedCertificateAttributeHelper.buildSubject(List.of(
                new PlatformCredential(path("/hirs/validation/ci_profiles/default/laptop.default.1.base.cer"))));

        assertEquals("Dell Inc.", value(subject, BCStyle.O));
        assertEquals("Latitude 5580", value(subject, BCStyle.CN));
        assertEquals("56LMWD2", value(subject, BCStyle.SERIALNUMBER));
    }

    /**
     * Tests that the subject is empty without a platform certificate.
     */
    @Test
    public void subjectIsEmptyWithoutAPlatformCertificate() {
        assertEquals(0, IssuedCertificateAttributeHelper.buildSubject(List.of()).getRDNs().length);
        assertEquals(0, IssuedCertificateAttributeHelper.buildSubject(null).getRDNs().length);
    }

    /**
     * Tests the subjectAltName for a TPM whose EK certificate states the TCG fields.
     *
     * @throws Exception an error occurs
     */
    @Test
    public void subjectAltNameFromAnEkCertificate() throws Exception {
        EndorsementCredential ek = new EndorsementCredential(path(NUC1_EC));

        Map<ASN1ObjectIdentifier, ASN1Sequence> names = otherNames(
                IssuedCertificateAttributeHelper.buildSubjectAlternativeName(ek, ek.getX509Certificate()
                        .getPublicKey()));

        ASN1Sequence hardwareModuleName = names.get(IssuedCertificateAttributeHelper.HARDWARE_MODULE_NAME);
        assertEquals(IssuedCertificateAttributeHelper.HW_TYPE_TPM_2_0, hardwareModuleName.getObjectAt(0));
        assertEquals("STM:571F806B47CCE79BFA35947CED88B8D1005AE09E:4B982E8DE5B9918BD874C259948513EACDC5D1CC",
                new String(ASN1OctetString.getInstance(hardwareModuleName.getObjectAt(1)).getOctets(),
                        StandardCharsets.US_ASCII));

        ASN1Sequence permanentIdentifier = names.get(IssuedCertificateAttributeHelper.PERMANENT_IDENTIFIER);
        assertEquals(HexFormat.of().withUpperCase().formatHex(sha256(ek.getX509Certificate().getEncoded())),
                ((ASN1String) permanentIdentifier.getObjectAt(0)).getString());
        assertEquals(IssuedCertificateAttributeHelper.EK_PERM_ID_SHA256, permanentIdentifier.getObjectAt(1));
    }

    /**
     * Tests that an EK certificate without the TPM manufacturer gives a hwSerialNum of the SHA-256 digest of the EK
     * public key.
     *
     * @throws Exception an error occurs
     */
    @Test
    public void ekCertificateWithoutTheTcgFieldsUsesTheKeyDigest() throws Exception {
        EndorsementCredential ek = new EndorsementCredential(path(CI_EC));
        PublicKey ekPublicKey = ek.getX509Certificate().getPublicKey();

        Map<ASN1ObjectIdentifier, ASN1Sequence> names = otherNames(
                IssuedCertificateAttributeHelper.buildSubjectAlternativeName(ek, ekPublicKey));

        assertArrayEquals(sha256(ekPublicKey.getEncoded()), ASN1OctetString.getInstance(
                names.get(IssuedCertificateAttributeHelper.HARDWARE_MODULE_NAME).getObjectAt(1)).getOctets());
        assertTrue(names.containsKey(IssuedCertificateAttributeHelper.PERMANENT_IDENTIFIER));
    }

    /**
     * Tests that without an EK certificate the subjectAltName holds only the hardwareModuleName
     *
     * @throws Exception an error occurs
     */
    @Test
    public void withoutAnEkCertificateOnlyTheHardwareModuleName() throws Exception {
        PublicKey ekPublicKey = new EndorsementCredential(path(NUC1_EC)).getX509Certificate().getPublicKey();

        Map<ASN1ObjectIdentifier, ASN1Sequence> names = otherNames(
                IssuedCertificateAttributeHelper.buildSubjectAlternativeName(null, ekPublicKey));

        assertEquals(1, names.size());
        assertArrayEquals(sha256(ekPublicKey.getEncoded()), ASN1OctetString.getInstance(
                names.get(IssuedCertificateAttributeHelper.HARDWARE_MODULE_NAME).getObjectAt(1)).getOctets());
    }

    /**
     * Tests reading the TCG vendor ID from tcg-at-tpmManufacturer values.
     */
    @Test
    public void vendorIdOfTheTpmManufacturer() {
        assertEquals(Optional.of("STM"), IssuedCertificateAttributeHelper.vendorId("id:53544D20"));
        assertEquals(Optional.of("IFX"), IssuedCertificateAttributeHelper.vendorId("id:49465800"));
        assertEquals(Optional.of("INTC"), IssuedCertificateAttributeHelper.vendorId("ID:494e5443"));
        assertFalse(IssuedCertificateAttributeHelper.vendorId("Infineon").isPresent());
        assertFalse(IssuedCertificateAttributeHelper.vendorId("id:4946Z").isPresent());
        assertFalse(IssuedCertificateAttributeHelper.vendorId("id:00000000").isPresent());
        assertFalse(IssuedCertificateAttributeHelper.vendorId(null).isPresent());
    }

    /**
     * Tests the LAK certificate policies.
     * verifiedTPMResidency and verifiedTPMRestricted, without qualifiers.
     */
    @Test
    public void attestationKeyPolicies() {
        CertificatePolicies policies = IssuedCertificateAttributeHelper.buildAttestationKeyPolicies();

        assertEquals(List.of(IssuedCertificateAttributeHelper.VERIFIED_TPM_RESIDENCY,
                        IssuedCertificateAttributeHelper.VERIFIED_TPM_RESTRICTED),
                Arrays.stream(policies.getPolicyInformation()).map(PolicyInformation::getPolicyIdentifier).toList());
        assertTrue(Arrays.stream(policies.getPolicyInformation()).allMatch(info -> info.getPolicyQualifiers() == null));
    }

    /**
     * Tests the LDevID certificate policies: verifiedTPMResidency and verifiedTPMFixed, without qualifiers.
     */
    @Test
    public void deviceIdentityKeyPolicies() {
        CertificatePolicies policies = IssuedCertificateAttributeHelper.buildDeviceIdentityKeyPolicies();

        assertEquals(List.of(IssuedCertificateAttributeHelper.VERIFIED_TPM_RESIDENCY,
                        IssuedCertificateAttributeHelper.VERIFIED_TPM_FIXED),
                Arrays.stream(policies.getPolicyInformation()).map(PolicyInformation::getPolicyIdentifier).toList());
        assertTrue(Arrays.stream(policies.getPolicyInformation()).allMatch(info -> info.getPolicyQualifiers() == null));
    }

    private static Map<ASN1ObjectIdentifier, ASN1Sequence> otherNames(final GeneralNames names) {
        return Arrays.stream(names.getNames())
                .filter(name -> name.getTagNo() == GeneralName.otherName)
                .map(name -> OtherName.getInstance(name.getName()))
                .collect(Collectors.toMap(OtherName::getTypeID, name -> ASN1Sequence.getInstance(name.getValue())));
    }

    private static String value(final X500Name name, final ASN1ObjectIdentifier type) {
        return IETFUtils.valueToString(name.getRDNs(type)[0].getFirst().getValue());
    }

    private static byte[] sha256(final byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private Path path(final String resource) throws URISyntaxException {
        return Path.of(getClass().getResource(resource).toURI());
    }
}
