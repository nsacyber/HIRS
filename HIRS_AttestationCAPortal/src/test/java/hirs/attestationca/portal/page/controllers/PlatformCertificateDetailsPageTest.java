package hirs.attestationca.portal.page.controllers;

import hirs.attestationca.persist.dto.PlatformCertificateDetails;
import hirs.attestationca.persist.entity.manager.CertificateRepository;
import hirs.attestationca.persist.entity.manager.ComponentResultRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.service.PlatformComponentResults;
import hirs.attestationca.portal.page.Page;
import hirs.attestationca.portal.page.PageControllerTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests the certificate details page for Platform Certificate 2.0 certificates: the page data paccor provides
 * and the rendered page.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public class PlatformCertificateDetailsPageTest extends PageControllerTest {

    private final String pagePath;

    @Autowired
    private CertificateRepository certificateRepository;

    @Autowired
    private ComponentResultRepository componentResultRepository;

    private EndorsementCredential endorsementCredential;

    private PlatformCredential base;

    private PlatformCredential delta;

    private PlatformCredential publicKeyCertificate;

    /**
     * Creates the test for the certificate details page.
     */
    public PlatformCertificateDetailsPageTest() {
        super(Page.CERTIFICATE_DETAILS);
        pagePath = getPagePath();
    }

    /**
     * Saves the test endorsement credential, its Platform Certificate 2.0 base, the
     * delta, and the public key certificate form of the base.
     *
     * @throws IOException if a test pattern cannot be read
     */
    @BeforeAll
    public void saveCertificates() throws IOException {
        endorsementCredential = certificateRepository.save((EndorsementCredential)
                getTestCertificate(EndorsementCredential.class, "/endorsement_credentials/nuc2_tpmcert.pem"));
        base = certificateRepository.save((PlatformCredential)
                getTestCertificate(PlatformCredential.class, "/platform_credentials/pc20_base_ac.pem"));
        PlatformComponentResults.save(base, componentResultRepository);
        delta = certificateRepository.save((PlatformCredential)
                getTestCertificate(PlatformCredential.class, "/platform_credentials/pc20_delta.pem"));
        publicKeyCertificate = certificateRepository.save((PlatformCredential)
                getTestCertificate(PlatformCredential.class, "/platform_credentials/pc20_base_pkc.pem"));
    }

    /**
     * Tests the base attribute certificate: its kind and profile, its holder linked to the endorsement credential,
     * its components with their traits, and the version 2.0 TBB security assertions.
     *
     * @throws Exception if the page cannot be shown
     */
    @Test
    public void baseAttributeCertificate() throws Exception {
        MvcResult result = show(base);
        Map<String, Object> data = initialData(result);
        PlatformCertificateDetails details = (PlatformCertificateDetails) data.get("details");
        assertEquals("Attribute certificate", details.certificateKind());
        assertEquals("2.0", details.profileVersion());
        assertEquals("endorsement", data.get("holderType"));
        assertEquals(endorsementCredential.getId().toString(), data.get("holderId"));
        final int components = 6;
        assertEquals(components, ((List<?>) data.get("componentResults")).size());
        assertEquals(components, ((Map<?, ?>) data.get("componentTraits")).size());
        assertEquals(components, ((Map<?, ?>) data.get("componentDisplays")).size());

        String page = result.getResponse().getContentAsString();
        assertTrue(page.contains("Platform Certificate Profile"), "profile row");
        assertTrue(page.contains("Platform Manufacturer"), "platform identity");
        assertTrue(page.contains("All traits"), "component traits");
        assertTrue(page.contains("Network Adapter › Ethernet Adapter"), "component class by name");
        assertTrue(page.contains("I210 Gigabit Network Connection"), "PCI device ID by name");
        assertTrue(page.contains("ISO 9000 Not Certified"), "TBB security assertions");
    }

    /**
     * Tests the delta: its holder is the endorsement credential, and it links to the base it builds on.
     *
     * @throws Exception if the page cannot be shown
     */
    @Test
    public void deltaLinksToItsBase() throws Exception {
        MvcResult result = show(delta);
        Map<String, Object> data = initialData(result);
        PlatformCertificateDetails details = (PlatformCertificateDetails) data.get("details");
        assertEquals("Delta", details.chainType());
        assertEquals(1, details.previousCertificates().size());
        assertEquals(base.getId(), details.previousCertificates().get(0).id());
        assertEquals(endorsementCredential.getId().toString(), data.get("holderId"));

        String page = result.getResponse().getContentAsString();
        assertTrue(page.contains("Previous Platform Certificates"), "previous certificates row");
        assertTrue(page.contains("id=" + base.getId()), "link to the base");
    }

    /**
     * Tests that the public key certificate links to the endorsement credential its cryptographic
     * anchors reference.
     *
     * @throws Exception if the page cannot be shown
     */
    @Test
    public void publicKeyCertificate() throws Exception {
        MvcResult result = show(publicKeyCertificate);
        Map<String, Object> data = initialData(result);
        assertEquals("Public key certificate",
                ((PlatformCertificateDetails) data.get("details")).certificateKind());
        assertEquals(true, data.get("publicKeyCertificate"));
        assertEquals(endorsementCredential.getId().toString(), data.get("holderId"));
        assertTrue(result.getResponse().getContentAsString().contains("Cryptographic Anchors"), "holder row");
    }

    private MvcResult show(final PlatformCredential certificate) throws Exception {
        return getMockMvc()
                .perform(MockMvcRequestBuilders.get(pagePath)
                        .param("id", certificate.getId().toString())
                        .param("type", "platform"))
                .andExpect(status().isOk())
                .andReturn();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> initialData(final MvcResult result) {
        return (Map<String, Object>) result.getModelAndView().getModel()
                .get(CertificateDetailsPageController.INITIAL_DATA);
    }
}
