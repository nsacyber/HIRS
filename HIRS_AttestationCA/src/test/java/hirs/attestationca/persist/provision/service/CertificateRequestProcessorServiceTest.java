package hirs.attestationca.persist.provision.service;

import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.provision.helper.IssuedCertificateAttributeHelper;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.PolicyInformation;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the {@link CertificateRequestProcessorService}.
 */
public class CertificateRequestProcessorServiceTest {

    private static final String PKI = "/validation/generated/pki/";

    private static final int VALIDITY_DAYS = 30;

    private static final int RSA_KEY_BITS = 2048;

    private static final int MIN_SERIAL_BITS = 64;

    private static final int MAX_SERIAL_BITS = 160;

    private static X509Certificate lak;

    private static X509Certificate ldevid;

    private static X509Certificate ca;

    private static PlatformCredential platform;

    /**
     * Issues a LAK and an LDevID certificate, signed by the generated test PKI's intermediate CA, for a device with
     * an EK certificate and a platform certificate.
     *
     * @throws Exception if a test pattern cannot be read or a certificate cannot be issued
     */
    @BeforeAll
    public static void issue() throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        ca = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
                Files.newInputStream(path(PKI + "intermediate.crt")));
        String pem = Files.readString(path(PKI + "intermediate.key"));
        PrivateKey caKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", ""))));
        CertificateRequestProcessorService service = new CertificateRequestProcessorService(
                null, null, null, null, null, caKey, ca, VALIDITY_DAYS);

        EndorsementCredential ek = new EndorsementCredential(path("/certificates/nuc-1/tpmcert.pem"));
        platform = new PlatformCredential(path("/validation/platform_credentials/plat_cert1.pem"));
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(RSA_KEY_BITS);
        Method generate = CertificateRequestProcessorService.class.getDeclaredMethod("generateCredential",
                PublicKey.class, boolean.class, EndorsementCredential.class, PublicKey.class, List.class,
                X509Certificate.class);
        generate.setAccessible(true);
        PublicKey ekPublicKey = ek.getX509Certificate().getPublicKey();
        lak = (X509Certificate) generate.invoke(service, generator.generateKeyPair().getPublic(), true, ek,
                ekPublicKey, List.of(platform), ca);
        ldevid = (X509Certificate) generate.invoke(service, generator.generateKeyPair().getPublic(), false, ek,
                ekPublicKey, List.of(platform), ca);
    }

    /**
     * Tests the fields both certificate types share.
     *
     * @throws Exception if a certificate cannot be read
     */
    @Test
    public void sharedFields() throws Exception {
        for (X509Certificate certificate : List.of(lak, ldevid)) {
            certificate.verify(ca.getPublicKey());
            int serialBits = certificate.getSerialNumber().bitLength();
            assertTrue(serialBits >= MIN_SERIAL_BITS && serialBits <= MAX_SERIAL_BITS,
                    "serial number bits: " + serialBits);
            X500Name subject = X500Name.getInstance(certificate.getSubjectX500Principal().getEncoded());
            assertEquals(platform.getModel(), IETFUtils.valueToString(subject.getRDNs(BCStyle.CN)[0].getFirst()
                    .getValue()));
            assertEquals(platform.getPlatformSerial(), IETFUtils.valueToString(
                    subject.getRDNs(BCStyle.SERIALNUMBER)[0].getFirst().getValue()));
            assertFalse(certificate.getCriticalExtensionOIDs().contains(Extension.subjectAlternativeName.getId()));
            X509CertificateHolder holder = new X509CertificateHolder(certificate.getEncoded());
            assertNotNull(holder.getExtension(Extension.authorityKeyIdentifier));
            assertNotNull(holder.getExtension(Extension.subjectKeyIdentifier));
            assertNotNull(holder.getExtension(Extension.subjectAlternativeName));
            assertEquals(new KeyUsage(KeyUsage.digitalSignature),
                    KeyUsage.fromExtensions(holder.getExtensions()));
            assertEquals(-1, certificate.getBasicConstraints());
        }
    }

    /**
     * Tests the LAK certificate.
     * Looking for tcg-kp-AIKCertificate, and the verifiedTPMResidency and verifiedTPMRestricted
     * policies.
     *
     * @throws Exception if the certificate cannot be read
     */
    @Test
    public void lakCertificate() throws Exception {
        X509CertificateHolder holder = new X509CertificateHolder(lak.getEncoded());
        assertTrue(ExtendedKeyUsage.fromExtensions(holder.getExtensions()).hasKeyPurposeId(
                KeyPurposeId.getInstance(IssuedCertificateAttributeHelper.TCG_KP_AIK_CERTIFICATE)));
        assertFalse(ExtendedKeyUsage.fromExtensions(holder.getExtensions()).hasKeyPurposeId(
                KeyPurposeId.id_kp_clientAuth));
        assertEquals(List.of(IssuedCertificateAttributeHelper.VERIFIED_TPM_RESIDENCY,
                        IssuedCertificateAttributeHelper.VERIFIED_TPM_RESTRICTED),
                Arrays.stream(CertificatePolicies.fromExtensions(holder.getExtensions()).getPolicyInformation())
                        .map(PolicyInformation::getPolicyIdentifier).toList());
    }

    /**
     * Tests the LDevID certificate.
     * Looking for id-kp-clientAuth, and the verifiedTPMResidency and verifiedTPMFixed policies.
     *
     * @throws Exception if the certificate cannot be read
     */
    @Test
    public void ldevidCertificate() throws Exception {
        X509CertificateHolder holder = new X509CertificateHolder(ldevid.getEncoded());
        assertTrue(ExtendedKeyUsage.fromExtensions(holder.getExtensions()).hasKeyPurposeId(
                KeyPurposeId.id_kp_clientAuth));
        assertFalse(ExtendedKeyUsage.fromExtensions(holder.getExtensions()).hasKeyPurposeId(
                KeyPurposeId.getInstance(IssuedCertificateAttributeHelper.TCG_KP_AIK_CERTIFICATE)));
        assertEquals(List.of(IssuedCertificateAttributeHelper.VERIFIED_TPM_RESIDENCY,
                        IssuedCertificateAttributeHelper.VERIFIED_TPM_FIXED),
                Arrays.stream(CertificatePolicies.fromExtensions(holder.getExtensions()).getPolicyInformation())
                        .map(PolicyInformation::getPolicyIdentifier).toList());
    }

    private static Path path(final String resource) throws Exception {
        return Path.of(CertificateRequestProcessorServiceTest.class.getResource(resource).toURI());
    }
}
