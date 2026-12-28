package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.manager.ComponentAttributeRepository;
import hirs.attestationca.persist.entity.userdefined.Certificate;
import hirs.attestationca.persist.entity.userdefined.certificate.CertificateAuthorityCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.attestationca.persist.exceptions.SupplyChainValidatorException;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.CertIOException;
import org.bouncycastle.cert.X509AttributeCertificateHolder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import paccor.crypto.TrustPathResult;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Date;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests the SupplyChainCredentialValidator and CredentialValidator class.
 * Migration note: Tests specifically for test Intel Nuc Platform Credentials
 * have been omitted, as there is no existing matching test Endorsement Credential
 * in the project resources.
 */
public class SupplyChainCredentialValidatorTest {

    /**
     * File name used to initialize a test KeyStore.
     */
    static final String KEY_STORE_FILE_NAME = "TestKeyStore";
    /**
     * SecureRandom instance.
     */
    static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final String JSON_FILE = "/config/component-class.json";

    private static final String SAMPLE_PACCOR_OUTPUT_TXT = "/hirs/validation/sample_paccor_output.txt";

    private static final String SAMPLE_PACCOR_OUTPUT_NOT_SPECIFIED_TXT
            = "/hirs/validation/sample_paccor_output_not_specified_values.txt";

    private static final String SAMPLE_TEST_PACCOR_CERT
            = "/validation/platform_credentials_2/paccor_platform_cert.crt";

    private static final String SAMPLE_PACCOR_OUTPUT_WITH_EXTRA_COMPONENT_TXT
            = "/hirs/validation/sample_paccor_output_with_extra_component.txt";

    private static final String CI_DEFAULT_PROFILE_PLATFORM_CERT
            = "/hirs/validation/ci_profiles/default/laptop.default.1.base.cer";

    private static final String CI_DEFAULT_PROFILE_PACCOR_OUTPUT_JSON
            = "/hirs/validation/ci_profiles/default/laptop_default_hw.json";

    private static final String TEST_SIGNING_KEY = "/validation/platform_credentials/ca.pub";

    private static final String TEST_PLATFORM_CRED =
            "/validation/platform_credentials/plat_cert1.pem";

    private static final String TEST_PLATFORM_CRED2 =
            "/validation/platform_credentials/pciids_plat_cert_2-0.pem";

    /**
     * Platform serial of NUC_PLATFORM_CERT_1_1.
     */
    private static final String NUC_PLATFORM_SERIAL_NUMBER = "GETY421001GV";

    private static final String TEST_EK_CERT = "/certificates/nuc-2/tpmcert.pem";

    private static final String TEST_EK_CERT_2 = "/certificates/nuc-1/tpmcert.pem";

    private static final String TEST_COMPONENT_MANUFACTURER = "Intel";

    private static final String TEST_COMPONENT_MODEL = "platform2018";

    private static final String TEST_COMPONENT_REVISION = "1.0";

    private static final String BAD_SERIAL = "BAD_SERIAL";

    //-------Actual ST Micro Endorsement Credential Certificate Chain!--------------
    private static final String EK_CERT = "";

    private static final String INT_CA_CERT02 = "/certificates/fakestmtpmekint02.pem";

    //-------Generated Intel Credential Certificate Chain--------------
    private static final String INTEL_PLATFORM_CERT =
            "/validation/platform_credentials/plat_cert3.pem";

    /**
     * Platform Certificate 1.1 base certificate bound to TEST_EK_CERT.
     */
    private static final String NUC_PLATFORM_CERT_1_1 =
            "/validation/platform_credentials/nuc_plat_cert_1-1.pem";

    private static final String NUC_PLATFORM_MANUFACTURER = "Intel";

    private static final String NUC_PLATFORM_MODEL = "DE3815TYKH";

    private static final String NUC_PLATFORM_VERSION = "H26998-402";

    private static final String INTEL_PLATFORM_CERT_3 =
            "/validation/platform_credentials/pciids_plat_cert_2-0.pem";

    private static final String INTEL_INT_CA =
            "/validation/platform_credentials/intel_chain/root/intermediate1.crt";

    private static final String FAKE_ROOT_CA =
            "/validation/platform_credentials/intel_chain/root/rootca.crt";

    private static final String FAKE_ROOT_CA_ORIG =
            "/certificates/fakeCA.pem";

    private static KeyStore keyStore;

    private static KeyStore emptyKeyStore;

    @Mock
    private ComponentAttributeRepository componentAttributeRepository;

    /**
     * Holds the AutoCloseable instance returned by openMocks.
     */
    private AutoCloseable mocks;

    /**
     * Sets up a KeyStore for testing.
     *
     * @throws KeyStoreException        if no Provider supports a KeyStoreSpi implementation for the
     *                                  specified type.
     * @throws NoSuchAlgorithmException if the algorithm used to check the integrity of the keystore
     *                                  cannot be found
     * @throws CertificateException     if any of the certificates in the keystore could not be loaded
     * @throws IOException              if there is an I/O or format problem with the keystore data,
     *                                  if a password is required but not given,
     *                                  or if the given password was incorrect
     */
    @BeforeAll
    public static void setUp() throws KeyStoreException, NoSuchAlgorithmException,
            CertificateException, IOException {
        Security.addProvider(new BouncyCastleProvider());

        keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        emptyKeyStore = KeyStore.getInstance(KeyStore.getDefaultType());

        char[] password = "password".toCharArray();
        keyStore.load(null, password);

        try (FileOutputStream fos = new FileOutputStream(KEY_STORE_FILE_NAME)) {
            keyStore.store(fos, password);
        }
    }

    /**
     * Ensures the key store file is deleted after testing.
     */
    @AfterAll
    public static void tearDown() {
        File f = new File(KEY_STORE_FILE_NAME);
        if (!f.delete()) {
            fail("file was not cleaned up");
        }
    }

    /**
     * Setup mocks.
     */
    @BeforeEach
    public void setUpBeforeEach() {
        mocks = MockitoAnnotations.openMocks(this);
    }

    /**
     * Tears down the mock instances.
     *
     * @throws Exception if there are any issues closing down mock instances
     */
    @AfterEach
    public void tearDownAfterEach() throws Exception {
        if (mocks != null) {
            mocks.close();
        }
    }

    /**
     * Checks if the ST Micro Endorsement Credential can be validated against the
     * ST/GlobalSIgn Certificate Chain.
     *
     * @throws IOException        if error occurs while reading files
     * @throws URISyntaxException if error occurs while reading files
     * @throws KeyStoreException  if error occurs while processing Keystore
     */
    @Test
    public final void testValidateEndorsementCredential()
            throws URISyntaxException, IOException, KeyStoreException {

        EndorsementCredential ekcert = new EndorsementCredential(Files.readAllBytes(
                Paths.get(Objects.requireNonNull(getClass().getResource(TEST_EK_CERT)).toURI()))
        );

        Certificate intermediateca02cert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(INT_CA_CERT02)).toURI()))
        );

        Certificate rootcacert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(FAKE_ROOT_CA_ORIG)).toURI()))
        );

        try {
            keyStore.setCertificateEntry("CA cert", rootcacert.getX509Certificate());
            keyStore.setCertificateEntry("Intel Intermediate Cert",
                    intermediateca02cert.getX509Certificate());

            AppraisalStatus result = CredentialValidator.validateEndorsementCredential(
                    ekcert, keyStore, true);
            assertEquals(AppraisalStatus.Status.PASS, result.getAppStatus());
            assertEquals(SupplyChainCredentialValidator.ENDORSEMENT_VALID, result.getMessage());
        } finally {
            keyStore.deleteEntry("Intel Intermediate Cert");
            keyStore.deleteEntry("CA cert");
        }
    }

    /**
     * Validates a generated cert chain pretending to be from Intel. Credential was generated
     * with an intermediate CA. This tests the entire chain of validation back to the root CA.
     *
     * @throws IOException        if error occurs while reading files
     * @throws KeyStoreException  if there's an issue string certs to the keystore
     * @throws URISyntaxException if a URI can't be processed
     */
    @Test
    public final void validateIntelPlatformCredentials()
            throws URISyntaxException, IOException, KeyStoreException {

        Certificate intermediatecacert =
                new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                        Objects.requireNonNull(getClass().getResource(INTEL_INT_CA)).toURI()))
                );

        Certificate rootcacert =
                new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                        Objects.requireNonNull(getClass().getResource(FAKE_ROOT_CA)).toURI()))
                );

        try {
            keyStore.setCertificateEntry("CA cert", rootcacert.getX509Certificate());
            keyStore.setCertificateEntry("Intel Intermediate Cert",
                    intermediatecacert.getX509Certificate());

            byte[] certBytes = Files.readAllBytes(Paths.get(
                    Objects.requireNonNull(SupplyChainCredentialValidatorTest.class.getResource(
                            INTEL_PLATFORM_CERT)).toURI()));

            PlatformCredential pc = new PlatformCredential(certBytes);

            // The test certificate has expired. Test will accept expired certs.
            AppraisalStatus result = CredentialValidator.validatePlatformCredential(
                    pc, keyStore, true);

            assertEquals(AppraisalStatus.Status.PASS, result.getAppStatus());
            assertEquals(SupplyChainCredentialValidator.PLATFORM_VALID, result.getMessage());
        } finally {
            keyStore.deleteEntry("Intel Intermediate Cert");
            keyStore.deleteEntry("CA cert");
        }
    }

    /**
     * Checks if a cert can be validated against the given public key.
     *
     * @throws IOException                   if error occurs while reading files
     * @throws InvalidKeySpecException       if error occurs while generating the PublicKey
     * @throws NoSuchAlgorithmException      if error occurs while getting RSA KeyFactory
     * @throws URISyntaxException            if error occurs constructing test cert path
     * @throws SupplyChainValidatorException if error occurs due to using null certificates
     */
    @Test
    public final void validateTestCertificateAgainstPublicKey()
            throws IOException, InvalidKeySpecException, NoSuchAlgorithmException,
            URISyntaxException, SupplyChainValidatorException {
        PlatformCredential credential = new PlatformCredential(Paths.get(
                Objects.requireNonNull(this.getClass().getResource(TEST_PLATFORM_CRED)).toURI()
        ));

        InputStream stream = this.getClass().getResourceAsStream(TEST_SIGNING_KEY);
        assert stream != null;
        PEMParser pemParser =
                new PEMParser(new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        SubjectPublicKeyInfo info = (SubjectPublicKeyInfo) pemParser.readObject();
        pemParser.close();
        PublicKey signingKey = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(info.getEncoded()));

        assertTrue(SupplyChainCredentialValidator.signatureMatchesPublicKey(
                credential.getX509AttributeCertificateHolder(), signingKey)
        );
    }

    /**
     * Negative test to check if validation against a public key can fail. Generates a random
     * key pair and attempts to validate it against the Intel cert, which is expected to fail.
     *
     * @throws IOException                   if error occurs while reading files
     * @throws URISyntaxException            if an error occurs while constructing test resource's URI
     * @throws SupplyChainValidatorException if error occurs due to using null certificates
     */
    @Test
    public final void checkTestCertificateAgainstInvalidPublicKey()
            throws IOException, URISyntaxException, SupplyChainValidatorException {
        PlatformCredential credential = new PlatformCredential(
                Paths.get(Objects.requireNonNull(this.getClass().getResource(TEST_PLATFORM_CRED)).toURI())
        );

        PublicKey invalidPublicKey = createKeyPair().getPublic();

        assertFalse(SupplyChainCredentialValidator.signatureMatchesPublicKey(
                credential.getX509AttributeCertificateHolder(), invalidPublicKey)
        );
    }

    /**
     * Creates a self-signed "CA" cert, intermediate cert signed by the "CA", and a sample "client"
     * cert signed by the intermediate cert. Attempts to validate the cert only against a Set
     * including the "CA" cert and the intermediate cert. Validation should pass because the entire
     * chain is included in the Set.
     *
     * @throws SupplyChainValidatorException if error occurs due to using null certificates
     */
    @Test
    public final void verifyX509CertificateAgainstIntermediate()
            throws SupplyChainValidatorException {
        KeyPair caKeyPair = createKeyPair();
        KeyPair intermediateKeyPair = createKeyPair();
        KeyPair targetKeyPair = createKeyPair();

        X509Certificate caCert = createSelfSignedCertificate(caKeyPair);
        X509Certificate intermediateCert =
                createCertSignedByAnotherCert(intermediateKeyPair, caKeyPair.getPrivate(), caCert, true);
        X509Certificate targetCert =
                createCertSignedByAnotherCert(targetKeyPair, intermediateKeyPair.getPrivate(),
                        intermediateCert, false);

        try {
            keyStore.setCertificateEntry("CA cert", caCert);
            keyStore.setCertificateEntry("Intermediate Cert", intermediateCert);

            assertTrue(SupplyChainCredentialValidator.verifyCertificate(targetCert,
                    keyStore));
        } catch (Exception e) {
            fail("Unexpected error occurred while verifying certificate", e);
        }
    }

    /**
     * Creates a self-signed "CA" cert, intermediate cert signed by the "CA", and a sample client
     * cert signed by the intermediate cert. Attempts to validate the cert only against the
     * self-signed cert, which fails as expected.
     *
     * @throws SupplyChainValidatorException if error occurs due to using null certificates
     */
    @Test
    public final void verifyX509CertificateFailsIfSigningCertNotInList()
            throws SupplyChainValidatorException {
        KeyPair caKeyPair = createKeyPair();
        KeyPair intermediateKeyPair = createKeyPair();
        KeyPair targetKeyPair = createKeyPair();

        X509Certificate caCert = createSelfSignedCertificate(caKeyPair);
        X509Certificate intermediateCert =
                createCertSignedByAnotherCert(intermediateKeyPair, caKeyPair.getPrivate(), caCert, true);
        X509Certificate targetCert =
                createCertSignedByAnotherCert(targetKeyPair, intermediateKeyPair.getPrivate(),
                        intermediateCert, false);

        try {
            keyStore.setCertificateEntry("CA cert", caCert);

            TrustPathResult path = SupplyChainCredentialValidator.checkCertificatePath(targetCert, keyStore, true);
            assertFalse(path.ok());
            assertFalse(path.issues().isEmpty());
        } catch (Exception e) {
            fail("Unexpected error occurred while verifying certificate", e);
        }
    }

    /**
     * Tests that an X509Certificate signed by a self-signed cert will pass validation.
     *
     * @throws SupplyChainValidatorException if error occurs due to using null certificates
     */
    @Test
    public final void verifyX509CertificateAgainstCA() throws SupplyChainValidatorException {
        KeyPair caKeyPair = createKeyPair();
        KeyPair targetKeyPair = createKeyPair();

        X509Certificate caCert = createSelfSignedCertificate(caKeyPair);
        X509Certificate targetCert =
                createCertSignedByAnotherCert(targetKeyPair, caKeyPair.getPrivate(), caCert, false);

        try {
            keyStore.setCertificateEntry("CA cert", caCert);

            assertTrue(SupplyChainCredentialValidator.verifyCertificate(targetCert,
                    keyStore));
        } catch (Exception e) {
            fail("Unexpected error occurred while verifying certificate", e);
        }
    }

    /**
     * Verifies that when the test device's serial number matches the platform credential's
     * board serial number, and the credential can be validated with the keystore,
     * validation passes. This should result in an error as keystores should never
     * be empty.
     *
     * @throws IOException        an error occurs when parsing the certificate
     * @throws URISyntaxException an error occurs parsing the certificate file path
     */
    @Test
    public final void verifyPlatformCredentialWithBadKeyStore()
            throws URISyntaxException, IOException {
        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidatorTest.class.getResource(
                        INTEL_PLATFORM_CERT)).toURI()));

        PlatformCredential pc = new PlatformCredential(certBytes);

        String expectedMessage = "Can't validate platform credential without an "
                + "initialized trust store";

        AppraisalStatus result = CredentialValidator.validatePlatformCredential(
                pc, emptyKeyStore, true);
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(expectedMessage, result.getMessage());
    }

    /**
     * Verifies that a null check is performed on the platform credential path
     * when validating platform credentials.
     */
    @Test
    public final void verifyPlatformCredentialNullCredentialPath() {
        String expectedMessage = "Can't validate platform credential without "
                + "a platform credential";

        AppraisalStatus result = CredentialValidator.validatePlatformCredential(
                null, keyStore, true);
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(expectedMessage, result.getMessage());
    }

    /**
     * Verifies that a null check is performed on the keyStore
     * when validating platform credentials.
     *
     * @throws IOException        an error occurs when parsing the certificate
     * @throws URISyntaxException an error occurs parsing the certificate file path
     */
    @Test
    public final void verifyPlatformCredentialNullKeyStore()
            throws URISyntaxException, IOException {
        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidatorTest.class.getResource(
                        INTEL_PLATFORM_CERT)).toURI()));

        PlatformCredential pc = new PlatformCredential(certBytes);

        String expectedMessage = "Can't validate platform credential without an "
                + "Issuer Cert in the Trust Store";

        AppraisalStatus result = CredentialValidator.validatePlatformCredential(pc, null,
                true);
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(expectedMessage, result.getMessage());
    }

    /**
     * Tests that issuer/subject distinguished names can be properly verified as equal even
     * if their elements are in different orders.
     *
     * @throws URISyntaxException            failed to read certificate
     * @throws IOException                   failed to read certificate
     * @throws SupplyChainValidatorException missing credential
     */

    @Test
    public final void testPlatformDnEquals() throws URISyntaxException, IOException,
            SupplyChainValidatorException {
        Certificate signingCert;
        signingCert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(INTEL_INT_CA)).toURI()))
        );

        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidator.class.getResource(
                        INTEL_PLATFORM_CERT)).toURI()));

        PlatformCredential pc = new PlatformCredential(certBytes);

        X509AttributeCertificateHolder attributeCert = pc.getX509AttributeCertificateHolder();

        X509Certificate caX509 = signingCert.getX509Certificate();

        assertTrue(SupplyChainCredentialValidator.issuerMatchesSubjectDN(
                attributeCert, caX509));
    }

    /**
     * Tests that issuer/subject distinguished names can be properly verified as being unequal
     * if their elements don't match.
     *
     * @throws URISyntaxException            failed to read certificate
     * @throws IOException                   failed to read certificate
     * @throws SupplyChainValidatorException missing credential
     */
    @Test
    public final void testPlatformDnNotEquals() throws URISyntaxException, IOException,
            SupplyChainValidatorException {
        Certificate signingCert;
        signingCert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(INTEL_INT_CA)).toURI()))
        );

        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidator.class.
                        getResource(TEST_PLATFORM_CRED)).toURI()));

        PlatformCredential pc = new PlatformCredential(certBytes);

        X509AttributeCertificateHolder attributeCert = pc.getX509AttributeCertificateHolder();

        X509Certificate caX509 = signingCert.getX509Certificate();

        assertFalse(SupplyChainCredentialValidator.issuerMatchesSubjectDN(
                attributeCert, caX509));
    }

    /**
     * Tests that issuer/subject distinguished names can be properly verified as equal.
     *
     * @throws URISyntaxException            failed to read certificate
     * @throws IOException                   failed to read certificate
     * @throws SupplyChainValidatorException missing credential
     */
    @Test
    public final void testEndorsementDnEquals() throws URISyntaxException, IOException,
            SupplyChainValidatorException {
        Certificate signingCert;
        signingCert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(INT_CA_CERT02)).toURI()))
        );

        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidator.class.getResource(
                        TEST_EK_CERT)).toURI()));

        EndorsementCredential ec = new EndorsementCredential(certBytes);

        X509Certificate x509Cert = ec.getX509Certificate();

        X509Certificate caX509 = signingCert.getX509Certificate();

        assertTrue(SupplyChainCredentialValidator.issuerMatchesSubjectDN(
                x509Cert, caX509));
    }

    /**
     * Tests that issuer/subject distinguished names can be properly verified as being unequal
     * if their elements don't match.
     *
     * @throws URISyntaxException            failed to read certificate
     * @throws IOException                   failed to read certificate
     * @throws SupplyChainValidatorException missing credential
     */
    @Test
    public final void testEndorsementDnNotEquals() throws URISyntaxException, IOException,
            SupplyChainValidatorException {
        Certificate signingCert;
        signingCert = new CertificateAuthorityCredential(Files.readAllBytes(Paths.get(
                Objects.requireNonNull(getClass().getResource(INTEL_INT_CA)).toURI()))
        );

        byte[] certBytes = Files.readAllBytes(Paths.get(
                Objects.requireNonNull(SupplyChainCredentialValidator.class.
                        getResource(TEST_EK_CERT)).toURI()));

        EndorsementCredential ec = new EndorsementCredential(certBytes);

        X509Certificate x509Cert = ec.getX509Certificate();

        X509Certificate caX509 = signingCert.getX509Certificate();

        assertFalse(SupplyChainCredentialValidator.issuerMatchesSubjectDN(
                x509Cert, caX509));
    }

    /**
     * Create a new X.509 public-key certificate signed by the given certificate.
     *
     * @param keyPair     KeyPair to create the cert for
     * @param signingKey  PrivateKey of the signing cert
     * @param signingCert signing cert
     * @param ca          true for a CA certificate (BasicConstraints cA, keyCertSign), false for an end entity
     * @return new X509Certificate
     */
    private X509Certificate createCertSignedByAnotherCert(final KeyPair keyPair,
                                                          final PrivateKey signingKey,
                                                          final X509Certificate signingCert,
                                                          final boolean ca) {
        final int timeRange = 10000;
        X509Certificate cert = null;
        try {

            X500Name issuerName = new X500Name(signingCert.getSubjectX500Principal().getName());
            X500Name subjectName = new X500Name("CN=Test V3 Certificate");
            BigInteger serialNumber = BigInteger.ONE;
            Date notBefore = new Date(System.currentTimeMillis() - timeRange);
            Date notAfter = new Date(System.currentTimeMillis() + timeRange);
            X509v3CertificateBuilder builder =
                    new JcaX509v3CertificateBuilder(issuerName, serialNumber, notBefore, notAfter,
                            subjectName, keyPair.getPublic());
            if (ca) {
                addCaExtensions(builder);
            }
            ContentSigner signer =
                    new JcaContentSignerBuilder("SHA1WithRSA").setProvider("BC").build(signingKey);
            return new JcaX509CertificateConverter().setProvider("BC").getCertificate(
                    builder.build(signer));
        } catch (Exception e) {
            fail("Exception occurred while creating a cert", e);
        }
        return cert;
    }

    /**
     * Marks a certificate as a CA, as RFC 5280 requires of a certificate that signs others: BasicConstraints with cA
     * set, and keyCertSign and cRLSign key usage, both critical.
     *
     * @param builder certificate under construction
     * @throws CertIOException if an extension cannot be added
     */
    private static void addCaExtensions(final X509v3CertificateBuilder builder) throws CertIOException {
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
    }

    /**
     * Creates a self-signed X.509 public-key CA certificate.
     *
     * @param pair KeyPair to create the cert for
     * @return self-signed X509Certificate
     */
    private X509Certificate createSelfSignedCertificate(final KeyPair pair) {
        Security.addProvider(new BouncyCastleProvider());
        final int timeRange = 10000;
        X509Certificate cert = null;
        try {

            X500Name issuerName = new X500Name("CN=Test Self-Signed V3 Certificate");
            X500Name subjectName = new X500Name("CN=Test Self-Signed V3 Certificate");
            BigInteger serialNumber = BigInteger.ONE;
            Date notBefore = new Date(System.currentTimeMillis() - timeRange);
            Date notAfter = new Date(System.currentTimeMillis() + timeRange);
            X509v3CertificateBuilder builder =
                    new JcaX509v3CertificateBuilder(issuerName, serialNumber, notBefore, notAfter,
                            subjectName, pair.getPublic());
            addCaExtensions(builder);
            ContentSigner signer =
                    new JcaContentSignerBuilder("SHA1WithRSA").setProvider("BC").build(
                            pair.getPrivate());
            return new JcaX509CertificateConverter().setProvider("BC").getCertificate(
                    builder.build(signer));
        } catch (Exception e) {
            fail("Exception occurred while creating a cert", e);
        }
        return cert;
    }

    /**
     * Creates a new RSA 1024-bit KeyPair using a Bouncy Castle Provider.
     *
     * @return new KeyPair
     */
    private KeyPair createKeyPair() {
        final int keySize = 1024;
        KeyPairGenerator gen;
        KeyPair keyPair = null;
        try {
            gen = KeyPairGenerator.getInstance("RSA", BouncyCastleProvider.PROVIDER_NAME);
            gen.initialize(keySize, SECURE_RANDOM);
            keyPair = gen.generateKeyPair();
        } catch (NoSuchAlgorithmException | NoSuchProviderException e) {
            fail("Error occurred while generating key pair", e);
        }
        return keyPair;
    }

}
