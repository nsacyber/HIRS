package hirs.attestationca.persist.validation;

import org.bouncycastle.cert.X509CertificateHolder;
import org.junit.jupiter.api.Test;
import paccor.cert.PlatformCertificate;
import paccor.io.EncodedObjectReader;
import paccor.json.HardwareManifestJsonHelper;
import paccor.validator.PlatformCertificateValidationService;
import paccor.validator.ValidityPolicy;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the generated platform certificate test patterns with paccor's validation service.
 */
public class GeneratedPlatformCertificateTestPatternsTest {

    private static final String GENERATED = "/validation/generated/";

    private static final String PC20_BASE = "pc20/base.json";

    private static final String PC20_CURRENT = "pc20/current.json";

    private static final String PC11_BASE = "pc11/base.json";

    private static final String PC11_CURRENT = "pc11/current.json";

    /**
     * Tests that the Platform Certificate 2.0 base attribute certificate passes against the manifest it describes.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20BaseAttributeCertificatePasses() throws Exception {
        assertPasses(validate("pc20_base_ac.pem", "intermediate.crt", PC20_BASE));
    }

    /**
     * Tests that the Platform Certificate 2.0 base public-key certificate passes against the manifest it describes.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20BasePublicKeyCertificatePasses() throws Exception {
        assertPasses(validate("pc20_base_pkc.pem", "intermediate.crt", PC20_BASE));
    }

    /**
     * Tests that the certificates that reference EKs in their cryptographic anchors or Targeting Information pass.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void certificatesReferencingEndorsementKeysPass() throws Exception {
        assertPasses(validate("pc20_base_ac_anchored.pem", "intermediate.crt", PC20_BASE));
        assertPasses(validate("pc20_base_pkc_other_ek.pem", "intermediate.crt", PC20_BASE));
        assertPasses(validate("pc11_base_targeted.pem", "intermediate.crt", PC11_BASE));
        assertPasses(validate("pc20_delta_anchored.pem", "intermediate.crt", PC20_CURRENT, "pc20_base_ac.pem"));
    }

    /**
     * Tests that the Platform Certificate 2.0 delta passes against the current manifest with its base as previous.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20DeltaPasses() throws Exception {
        assertPasses(validate("pc20_delta.pem", "intermediate.crt", PC20_CURRENT, "pc20_base_ac.pem"));
    }

    /**
     * Tests that the Platform Certificate 2.0 rebase passes with its whole previous chain, and fails without the base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20RebaseNeedsItsWholeChain() throws Exception {
        assertPasses(validate("pc20_rebase.pem", "intermediate.crt", PC20_CURRENT,
                "pc20_base_ac.pem", "pc20_delta.pem"));
        assertFails(validate("pc20_rebase.pem", "intermediate.crt", PC20_CURRENT, "pc20_delta.pem"),
                "Missing previous platform certificate");
    }

    /**
     * Tests that the Platform Certificate 1.1 base and delta pass; the delta's holder is the base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11BaseAndDeltaPass() throws Exception {
        assertPasses(validate("pc11_base.pem", "intermediate.crt", PC11_BASE));
        assertPasses(validate("pc11_delta.pem", "intermediate.crt", PC11_CURRENT, "pc11_base.pem"));
    }

    /**
     * Tests that a delta removing a component its base does not have fails.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void unapplicableDeltaFails() throws Exception {
        assertFails(validate("neg_delta_unapplicable.pem", "intermediate.crt", PC20_CURRENT, "pc20_base_ac.pem"),
                "delta components could not be applied");
    }

    /**
     * Tests that a delta fails when its previous certificate is an impostor with the base's issuer and serial number.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deltaWithImpostorBaseFails() throws Exception {
        assertFails(validate("pc20_delta.pem", "intermediate.crt", PC20_CURRENT, "neg_chain_impostor_base.pem"),
                "Missing previous platform certificate");
    }

    /**
     * Tests that a certificate issued by a CA outside the trust anchors fails.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void untrustedIssuerFails() throws Exception {
        assertFails(validate("neg_untrusted_issuer.pem", "untrusted.crt", PC20_BASE),
                "No supplied certificate named C=US,O=HIRS Test,CN=HIRS Test Untrusted CA");
    }

    /**
     * Tests that an expired certificate fails when validity is enforced.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void expiredCertificateFails() throws Exception {
        assertFails(validate("neg_expired.pem", "intermediate.crt", PC20_BASE), "platform certificate EXPIRED");
    }

    /**
     * Tests that the base fails against the manifest of the platform after the delta.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void baseFailsAgainstChangedPlatform() throws Exception {
        assertFails(validate("pc20_base_ac.pem", "intermediate.crt", PC20_CURRENT),
                "Component not found in certificate");
    }

    /**
     * Validates a generated test pattern with the test root as trust anchor and validity enforced.
     *
     * @param certificate the platform certificate, under validation/generated
     * @param issuer      the issuer certificate, under validation/generated/pki
     * @param manifest    the reported manifest (paccorOutput), under validation/generated
     * @param previous    previous platform certificates, under validation/generated
     * @return paccor's detailed result
     * @throws IOException        if a test pattern cannot be read
     * @throws URISyntaxException if there is a problem constructing a test pattern's URI
     */
    private PlatformCertificateValidationService.Result validate(final String certificate, final String issuer,
                                                                  final String manifest, final String... previous)
            throws IOException, URISyntaxException {
        List<PlatformCertificate> previousCertificates = Arrays.stream(previous)
                .map(name -> PlatformCertificate.load(read(GENERATED + name)))
                .toList();
        return PlatformCertificateValidationService.builder()
                .issuerCertificate(certificate("pki/" + issuer))
                .trustAnchors(List.of(certificate("pki/root.crt")))
                .componentsManifest(
                        HardwareManifestJsonHelper.fromJson(Files.readString(resource(GENERATED + manifest))))
                .previousCertificates(previousCertificates)
                .validityPolicy(ValidityPolicy.ENFORCED)
                .build()
                .validateDetailed(PlatformCertificate.load(read(GENERATED + certificate)));
    }

    private static void assertPasses(final PlatformCertificateValidationService.Result result) {
        assertTrue(result.report().ok(), () -> "expected to pass: " + result.issues());
    }

    private static void assertFails(final PlatformCertificateValidationService.Result result, final String reason) {
        assertFalse(result.report().ok(), "expected to fail");
        assertTrue(result.issues().stream().anyMatch(issue -> issue.contains(reason)),
                () -> "expected an issue containing \"" + reason + "\": " + result.issues());
    }

    private X509CertificateHolder certificate(final String name) throws URISyntaxException {
        return EncodedObjectReader.certificate(new File(resource(GENERATED + name).toUri())).orElseThrow();
    }

    private byte[] read(final String name) {
        try {
            return Files.readAllBytes(resource(name));
        } catch (IOException | URISyntaxException e) {
            throw new IllegalStateException("Cannot read test resource " + name, e);
        }
    }

    private Path resource(final String name) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(getClass().getResource(name), name).toURI());
    }
}
