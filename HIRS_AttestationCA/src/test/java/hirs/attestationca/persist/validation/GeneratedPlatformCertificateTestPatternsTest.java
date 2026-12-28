package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.enums.AppraisalStatus;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import paccor.io.EncodedObjectReader;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the generated platform certificate test patterns with the ACA's platform credential validation: signature,
 * trust path to the test root, validity and the Platform Certificate Profile. Their components and chains are
 * checked in {@link PlatformAttributeValidatorTest}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GeneratedPlatformCertificateTestPatternsTest {

    private static final String GENERATED = "/validation/generated/";

    private KeyStore trustStore;

    /**
     * Makes the trust store of the test PKI: the root and the intermediate that issues the test patterns.
     *
     * @throws Exception if the test PKI cannot be read
     */
    @BeforeAll
    public void loadTrustStore() throws Exception {
        trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        for (String name : new String[]{"root.crt", "intermediate.crt"}) {
            trustStore.setCertificateEntry(name, new JcaX509CertificateConverter().getCertificate(
                    EncodedObjectReader.certificate(new File(resource(GENERATED + "pki/" + name).toUri()))
                            .orElseThrow()));
        }
    }

    /**
     * Tests that every positive test pattern passes with expired certificates refused.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void positivesPass() throws Exception {
        for (String certificate : List.of("pc20_base_ac.pem", "pc20_base_pkc.pem", "pc20_base_ac_anchored.pem",
                "pc20_base_pkc_other_ek.pem", "pc20_delta.pem", "pc20_delta_anchored.pem", "pc20_rebase.pem",
                "pc11_base.pem", "pc11_base_targeted.pem", "pc11_delta.pem")) {
            AppraisalStatus result = validate(certificate, false);
            assertEquals(AppraisalStatus.Status.PASS, result.getAppStatus(), certificate + ": " + result.getMessage());
        }
    }

    /**
     * Tests that a certificate issued by a CA outside the trust store fails.
     *
     * @throws Exception if the test pattern cannot be read
     */
    @Test
    public void untrustedIssuerFails() throws Exception {
        assertFails(validate("neg_untrusted_issuer.pem", false),
                "The certificate signature did not verify with any supplied issuer certificate.");
    }

    /**
     * Tests that an expired certificate fails unless the policy accepts expired certificates.
     *
     * @throws Exception if the test pattern cannot be read
     */
    @Test
    public void expiredCertificateFailsUnlessAccepted() throws Exception {
        assertFails(validate("neg_expired.pem", false), "platform certificate EXPIRED");
        AppraisalStatus accepted = validate("neg_expired.pem", true);
        assertEquals(AppraisalStatus.Status.PASS, accepted.getAppStatus(), accepted.getMessage());
    }

    private AppraisalStatus validate(final String certificate, final boolean acceptExpired)
            throws IOException, URISyntaxException {
        return CredentialValidator.validatePlatformCredential(
                new PlatformCredential(resource(GENERATED + certificate)), trustStore, acceptExpired);
    }

    private static void assertFails(final AppraisalStatus result, final String reason) {
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus(), result.getMessage());
        assertTrue(result.getMessage().contains(reason), result.getMessage());
    }

    private Path resource(final String name) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(getClass().getResource(name), name).toURI());
    }
}
