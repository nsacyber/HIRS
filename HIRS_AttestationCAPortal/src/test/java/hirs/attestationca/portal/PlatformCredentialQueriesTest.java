package hirs.attestationca.portal;

import hirs.attestationca.persist.entity.manager.CertificateRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.portal.page.PageTestConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the native queries that find a platform certificate's kind and public key, against the test database.
 */
@SpringBootTest
@ContextConfiguration(classes = PageTestConfiguration.class)
@ActiveProfiles("test")
public class PlatformCredentialQueriesTest {

    @Autowired
    private CertificateRepository certificateRepository;

    /**
     * Clears the database after each test.
     */
    @AfterEach
    public void afterEach() {
        certificateRepository.deleteAll();
    }

    /**
     * Tests that attribute certificates are found by holder, and certificates that reference EK certificates in their
     * cryptographic anchors by that flag.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void platformCredentialsAreFoundByHolderAndReferences() throws Exception {
        PlatformCredential ac = certificateRepository.save(load("/platform_credentials/nuc_plat_cert_1-1.pem"));
        PlatformCredential pkc = certificateRepository.save(load("/platform_credentials/pc20_base_pkc.pem"));

        assertEquals(List.of(pkc.getId()), ids(certificateRepository.getPcReferencingEndorsementCredentials()));
        assertEquals(List.of(ac.getId()), ids(certificateRepository.getByHolderSerialNumber(
                ac.getHolderSerialNumber())));
    }

    private PlatformCredential load(final String resource) throws Exception {
        return new PlatformCredential(Path.of(Objects.requireNonNull(getClass().getResource(resource), resource)
                .toURI()));
    }

    private static List<Object> ids(final List<PlatformCredential> credentials) {
        return credentials.stream().<Object>map(PlatformCredential::getId).toList();
    }
}
