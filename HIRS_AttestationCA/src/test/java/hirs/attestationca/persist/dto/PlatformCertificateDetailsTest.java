package hirs.attestationca.persist.dto;

import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests what the certificate details page shows of platform certificates.
 */
public class PlatformCertificateDetailsTest {

    private static final String GENERATED = "/validation/generated/";

    /**
     * Tests the Platform Certificate 2.0 base: kind, profile, platform identity and the version 2.0 TBB traits.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20Base() throws Exception {
        PlatformCredential base = credential(GENERATED + "pc20_base_ac.pem");
        PlatformCertificateDetails details = PlatformCertificateDetails.of(base, List.of(base));
        assertEquals("Attribute certificate", details.certificateKind());
        assertEquals("Base", details.chainType());
        assertEquals("2.0", details.profileVersion());
        assertEquals("2.0.43", details.credentialSpecification());
        assertEquals(List.of("Platform Manufacturer", "Platform Model", "Platform Version", "Platform Serial"),
                details.platformIdentity().stream().map(PlatformCertificateDetails.TraitRow::name).toList());
        final int serialRow = 3;
        assertEquals("GETY421001GV", details.platformIdentity().get(serialRow).value());
        assertNotNull(details.tbbSecurityAssertions());
        assertNull(details.tbbSecurityAssertions().version(), "version 2.0 TBB traits have no version");
        assertFalse(details.tbbSecurityAssertions().iso9000Certified());
        assertTrue(details.previousCertificates().isEmpty());

        PlatformCredential publicKeyCertificate = credential(GENERATED + "pc20_base_pkc.pem");
        assertEquals("Public key certificate",
                PlatformCertificateDetails.of(publicKeyCertificate, List.of()).certificateKind());
    }

    /**
     * Tests that a Platform Certificate 2.0 rebase links to the base and delta it lists as previous certificates.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20RebaseLinksItsPreviousCertificates() throws Exception {
        PlatformCredential base = credential(GENERATED + "pc20_base_ac.pem");
        PlatformCredential delta = credential(GENERATED + "pc20_delta.pem");
        PlatformCredential rebase = credential(GENERATED + "pc20_rebase.pem");
        PlatformCertificateDetails details = PlatformCertificateDetails.of(rebase, List.of(base, delta, rebase));
        assertEquals("Rebase", details.chainType());
        assertEquals(List.of("Base", "Delta"), details.previousCertificates().stream()
                .map(PlatformCertificateDetails.CertificateLink::type).toList());
        assertEquals(List.of(base.getId(), delta.getId()), details.previousCertificates().stream()
                .map(PlatformCertificateDetails.CertificateLink::id).toList());
        assertTrue(details.previousCertificates().get(0).identifier().contains("serial 20:01"));

        PlatformCertificateDetails unknown = PlatformCertificateDetails.of(rebase, List.of(rebase));
        assertNull(unknown.previousCertificates().get(0).id(), "a previous certificate not in the ACA is not linked");
    }

    /**
     * Tests that a Platform Certificate 1.1 delta links to the base its holder names.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11DeltaLinksTheCertificateItsHolderNames() throws Exception {
        PlatformCredential base = credential(GENERATED + "pc11_base.pem");
        PlatformCredential delta = credential(GENERATED + "pc11_delta.pem");
        PlatformCertificateDetails details = PlatformCertificateDetails.of(delta, List.of(base, delta));
        assertEquals("1.1", details.profileVersion());
        assertEquals(1, details.previousCertificates().size());
        assertEquals(base.getId(), details.previousCertificates().get(0).id());
        assertEquals("Base", details.previousCertificates().get(0).type());
    }

    /**
     * Tests a Platform Certificate 1.0 with Common Criteria, FIPS, RTM and ISO 9000 assertions, platform properties
     * and configuration URIs.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void tbbSecurityAssertionsVersion1() throws Exception {
        PlatformCredential pc = credential("/validation/platform_credentials/plat_cert3.pem");
        PlatformCertificateDetails details = PlatformCertificateDetails.of(pc, List.of(pc));
        PlatformCertificateDetails.TbbAssertions tbb = details.tbbSecurityAssertions();
        assertEquals("1", tbb.version());
        assertEquals("hybrid", tbb.rtmType());
        assertEquals("level 7", tbb.commonCriteria().assuranceLevel());
        assertEquals("evaluation completed", tbb.commonCriteria().evaluationStatus());
        assertEquals("https://www.intel.com/protectionprofile.pdf", tbb.commonCriteria().profileUri().uri());
        assertEquals("140-2", tbb.fips().version());
        assertEquals("level 4", tbb.fips().level());
        assertEquals("https://www.intel.com/isocertification.pdf", tbb.iso9000Uri());
        assertEquals(List.of("vPro", "AMT"), details.platformProperties().stream()
                .map(PlatformCertificateDetails.PropertyRow::name).toList());
        assertEquals("https://www.intel.com/PCRs.xml", details.platformConfigurationUri().uri());
        assertEquals("https://www.intel.com/platformproperties.xml", details.platformPropertiesUri().uri());
    }

    /**
     * Tests that serial numbers are shown as whole hex octets.
     */
    @Test
    public void serialTextUsesWholeOctets() {
        final int hex = 16;
        assertEquals("20:01", PlatformCertificateDetails.serialText(new BigInteger("2001", hex)));
        assertEquals("01:02:03", PlatformCertificateDetails.serialText(new BigInteger("10203", hex)));
    }

    private PlatformCredential credential(final String resource) throws IOException, URISyntaxException {
        PlatformCredential pc = new PlatformCredential(
                Path.of(Objects.requireNonNull(getClass().getResource(resource), resource).toURI()));
        pc.setId(UUID.randomUUID());
        return pc;
    }
}
