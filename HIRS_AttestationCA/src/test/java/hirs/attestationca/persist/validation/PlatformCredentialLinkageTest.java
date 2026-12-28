package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests how platform certificates link to their endorsement credential and to each other, with the generated test
 * patterns.
 */
public class PlatformCredentialLinkageTest {

    private static final String GENERATED = "/validation/generated/";

    private static final String NUC_EK = "/certificates/nuc-2/tpmcert.pem";

    private static final String OTHER_EK = "/certificates/nuc-1/tpmcert.pem";

    /**
     * Tests that a Platform Certificate 2.0 attribute certificate is bound to the EK its holder names, and no other.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void attributeCertificateIsBoundThroughItsHolder() throws Exception {
        PlatformCredential pc = platformCredential("pc20_base_ac.pem");
        assertTrue(pc.isBoundTo(endorsementCredential(NUC_EK)));
        assertFalse(pc.isBoundTo(endorsementCredential(OTHER_EK)));
        assertFalse(pc.isPublicKeyCertificate());
    }

    /**
     * Tests that a Platform Certificate 2.0 public key certificate is bound to the EK its cryptographic anchors name by
     * issuer and serial number, and no other.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void publicKeyCertificateIsBoundThroughItsCryptographicAnchors() throws Exception {
        PlatformCredential pc = platformCredential("pc20_base_pkc.pem");
        EndorsementCredential nucEk = endorsementCredential(NUC_EK);
        assertTrue(pc.isPublicKeyCertificate());
        assertTrue(pc.isReferencesEndorsementCredentials());
        assertTrue(pc.isBoundTo(nucEk));
        assertFalse(pc.isBoundTo(endorsementCredential(OTHER_EK)));
        assertEquals(List.of(nucEk.getSerialNumber()), pc.getEndorsementCredentialSerialNumbers());
    }

    /**
     * Tests that a public key certificate whose cryptographic anchors name another EK is not bound to the NUC's EK.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void publicKeyCertificateOfAnotherEkIsNotBound() throws Exception {
        PlatformCredential pc = platformCredential("pc20_base_pkc_other_ek.pem");
        assertFalse(pc.isBoundTo(endorsementCredential(NUC_EK)));
        assertTrue(pc.isBoundTo(endorsementCredential(OTHER_EK)));
    }

    /**
     * Tests that a Platform Certificate 2.0 attribute certificate is bound to the EK its holder names and to the EK
     * its cryptographic anchors name by the hash over its signature. A hash gives no serial number to look up.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void attributeCertificateIsBoundThroughItsCryptographicAnchors() throws Exception {
        PlatformCredential pc = platformCredential("pc20_base_ac_anchored.pem");
        EndorsementCredential otherEk = endorsementCredential(OTHER_EK);
        assertTrue(pc.isReferencesEndorsementCredentials());
        assertTrue(pc.isBoundTo(otherEk));
        assertTrue(pc.isBoundTo(endorsementCredential(NUC_EK)));
        assertEquals(List.of(otherEk.getSerialNumber()), pc.getEndorsementCredentialSerialNumbers());
    }

    /**
     * Tests that a Platform Certificate 1.1 is bound to the EK its holder names and to the additional EK its
     * Targeting Information names. The target's serial number is looked up read as decimal and as hexadecimal.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11IsBoundThroughItsTargetingInformation() throws Exception {
        PlatformCredential pc = platformCredential("pc11_base_targeted.pem");
        EndorsementCredential nucEk = endorsementCredential(NUC_EK);
        EndorsementCredential otherEk = endorsementCredential(OTHER_EK);
        assertTrue(pc.isReferencesEndorsementCredentials());
        assertTrue(pc.isBoundTo(otherEk));
        assertTrue(pc.isBoundTo(nucEk));
        List<BigInteger> serialNumbers = pc.getEndorsementCredentialSerialNumbers();
        assertEquals(otherEk.getSerialNumber(), serialNumbers.get(0), "the holder first");
        assertTrue(serialNumbers.contains(nucEk.getSerialNumber()), serialNumbers::toString);
    }

    /**
     * Tests that a certificate bound only through its holder does not reference other EK certificates.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void holderOnlyCertificateReferencesNoOtherEk() throws Exception {
        assertFalse(platformCredential("pc20_base_ac.pem").isReferencesEndorsementCredentials());
        assertFalse(platformCredential("pc11_base.pem").isReferencesEndorsementCredentials());
    }

    /**
     * Tests that a public key certificate without platform content, such as an EK certificate, is not accepted as a
     * platform credential.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void endorsementCertificateIsNotAPlatformCredential() throws Exception {
        IOException e = assertThrows(IOException.class, () -> new PlatformCredential(path(NUC_EK)));
        assertTrue(e.getMessage().contains("not a platform certificate"), e.getMessage());
    }

    /**
     * Tests that a Platform Certificate 2.0 delta builds on its base: both hold the same EK.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20DeltaBuildsOnItsBase() throws Exception {
        AppraisalStatus result = validateDeltas(platformCredential("pc20_base_ac.pem"),
                platformCredential("pc20_delta.pem"));
        assertEquals(PlatformAttributeValidator.NO_COMPONENTS, result.getMessage(),
                "the linkage checks come first and should pass");
    }

    /**
     * Tests that a Platform Certificate 1.1 delta builds on its base: its holder names the base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11DeltaBuildsOnItsBase() throws Exception {
        AppraisalStatus result = validateDeltas(platformCredential("pc11_base.pem"),
                platformCredential("pc11_delta.pem"));
        assertEquals(PlatformAttributeValidator.NO_COMPONENTS, result.getMessage(),
                "the linkage checks come first and should pass");
    }

    /**
     * Tests that a delta whose cryptographic anchors add another EK binds the chain to that EK.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deltaBindsTheChainToTheEkItsAnchorsAdd() throws Exception {
        PlatformCredential base = platformCredential("pc20_base_ac.pem");
        PlatformCredential delta = platformCredential("pc20_delta_anchored.pem");
        EndorsementCredential otherEk = endorsementCredential(OTHER_EK);
        assertFalse(base.isBoundTo(otherEk));
        assertTrue(delta.isBoundTo(otherEk));

        AppraisalStatus withDelta = validateDeltas(otherEk, base, delta);
        assertEquals(PlatformAttributeValidator.NO_COMPONENTS, withDelta.getMessage(),
                "the linkage checks come first and should pass");

        AppraisalStatus baseAlone = validateDeltas(otherEk, base);
        assertEquals(AppraisalStatus.Status.FAIL, baseAlone.getAppStatus());
        assertTrue(baseAlone.getMessage().startsWith("No Platform Credential of the chain references"),
                baseAlone.getMessage());
    }

    /**
     * Tests that a delta from another chain is rejected: the Platform Certificate 1.1 delta names the 1.1 base, not
     * the 2.0 base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deltaOfAnotherChainIsRejected() throws Exception {
        PlatformCredential delta = platformCredential("pc11_delta.pem");
        AppraisalStatus result = validateDeltas(platformCredential("pc20_base_ac.pem"), delta);
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals("Delta Certificate (" + delta.getSerialNumber()
                + ") does not build on the base or another delta in the chain", result.getMessage());
    }

    private AppraisalStatus validateDeltas(final PlatformCredential base, final PlatformCredential... deltas)
            throws IOException, URISyntaxException {
        return validateDeltas(endorsementCredential(NUC_EK), base, deltas);
    }

    private AppraisalStatus validateDeltas(final EndorsementCredential endorsementCredential,
                                           final PlatformCredential base, final PlatformCredential... deltas)
            throws IOException {
        return CredentialValidator.validatePlatformCredentialAttributes(base, List.of(deltas), new DeviceInfoReport(),
                endorsementCredential, List.of(), null, null, UUID.randomUUID(),
                new PlatformAttributeValidator.Policy(false, false, true, false));
    }

    private PlatformCredential platformCredential(final String name) throws IOException, URISyntaxException {
        return new PlatformCredential(path(GENERATED + name));
    }

    private EndorsementCredential endorsementCredential(final String resource)
            throws IOException, URISyntaxException {
        return new EndorsementCredential(path(resource));
    }

    private Path path(final String resource) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(getClass().getResource(resource), resource).toURI());
    }
}
