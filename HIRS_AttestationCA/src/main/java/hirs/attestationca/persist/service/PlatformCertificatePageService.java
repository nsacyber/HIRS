package hirs.attestationca.persist.service;

import hirs.attestationca.persist.entity.manager.EndorsementCertificateRepository;
import hirs.attestationca.persist.entity.manager.PlatformCertificateRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import paccor.diagnostics.CertificateDiagnostics;
import paccor.validator.SpecificationValidationReport;
import paccor.validator.SpecificationValidator;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;

/**
 * Service class responsible for encapsulating all business logic related to the Platform Certificate
 * Page.
 */
@Service
@Slf4j
public class PlatformCertificatePageService {
    private final PlatformCertificateRepository platformCertificateRepository;
    private final EndorsementCertificateRepository endorsementCertificateRepository;

    /**
     * Constructor for the Platform Certificate Page service.
     *
     * @param platformCertificateRepository    platform certificate repository
     * @param endorsementCertificateRepository endorsement certificate repository
     */
    @Autowired
    public PlatformCertificatePageService(final PlatformCertificateRepository platformCertificateRepository,
                                          final EndorsementCertificateRepository endorsementCertificateRepository) {
        this.platformCertificateRepository = platformCertificateRepository;
        this.endorsementCertificateRepository = endorsementCertificateRepository;
    }

    /**
     * Retrieves a page of {@link PlatformCredential} objects using the provided archive flag and pageable value.
     *
     * @param archiveFlag archive flag
     * @param pageable    pageable
     * @return a page of {@link PlatformCredential} objects
     */
    public Page<PlatformCredential> findPlatformCertificatesByArchiveFlag(final boolean archiveFlag,
                                                                          final Pageable pageable) {
        return platformCertificateRepository.findByArchiveFlag(archiveFlag, pageable);
    }

    /**
     * Finds an endorsement credential a platform certificate is bound to, by the serial numbers it names (an
     * attribute certificate's holder first, then its cryptographic anchors or Targeting Information), confirmed with
     * {@link PlatformCredential#isBoundTo}. An EK certificate referenced only by a hash over its signature is not
     * found.
     *
     * @param platformCredential the platform certificate
     * @return the endorsement credential, or null if none is stored
     */
    public EndorsementCredential findBoundEndorsementCredential(final PlatformCredential platformCredential) {
        try {
            for (BigInteger serialNumber : platformCredential.getEndorsementCredentialSerialNumbers()) {
                for (EndorsementCredential candidate : endorsementCertificateRepository.findBySerialNumber(
                        serialNumber)) {
                    if (platformCredential.isBoundTo(candidate)) {
                        return candidate;
                    }
                }
            }
        } catch (IOException e) {
            log.warn("Could not match platform certificate {} to an endorsement credential",
                    platformCredential.getSerialNumber(), e);
        }
        return null;
    }

    /**
     * Retrieves the total number of records stored in the {@link PlatformCertificateRepository}.
     *
     * @return total number of records stored in the {@link PlatformCertificateRepository}.
     */
    public long findPlatformCertificateRepositoryCount() {
        return platformCertificateRepository.countByArchiveFlag(false);
    }

    /**
     * Attempts to parse the provided file in order to create a {@link PlatformCredential} object.
     *
     * @param file          file
     * @param errorMessages contains any error messages that will be displayed on the page
     * @return a {@link PlatformCredential} object
     */
    public PlatformCredential parsePlatformCertificate(final MultipartFile file, final List<String> errorMessages) {
        log.info("Received platform certificate file of size: {}", file.getSize());

        byte[] fileBytes;
        final String fileName = file.getOriginalFilename();
        try {
            fileBytes = file.getBytes();
        } catch (IOException ioEx) {
            final String failMessage =
                    String.format("Failed to read uploaded platform certificate file (%s): ", fileName);
            log.error(failMessage, ioEx);
            errorMessages.add(failMessage + ioEx.getMessage());
            return null;
        }
        try {
            return new PlatformCredential(fileBytes);
        } catch (IOException | IllegalArgumentException | IllegalStateException ex) {
            final String failMessage =
                    String.format("Failed to parse uploaded platform certificate file (%s): ", fileName);
            log.error(failMessage, ex);
            logDiagnostics(fileName, fileBytes);
            errorMessages.add(failMessage + ex.getMessage());
            return null;
        }
    }

    /**
     * Checks an uploaded platform certificate against the Platform Certificate Profile it declares, with paccor's
     * specification check. When it does not conform, paccor's diagnostics of the
     * certificate are logged.
     *
     * @param platformCredential the uploaded platform certificate
     * @param fileName           the uploaded file's name, for the log
     * @return any specification issues
     */
    public List<String> specificationIssues(final PlatformCredential platformCredential, final String fileName) {
        try {
            SpecificationValidationReport report =
                    SpecificationValidator.validate(platformCredential.getPlatformCertificate());
            if (!report.ok()) {
                log.warn("Uploaded platform certificate {} does not conform to its Platform Certificate Profile: {}",
                        fileName, report.issues());
                logDiagnostics(fileName, platformCredential.getRawBytes());
            }
            return report.issues();
        } catch (IOException e) {
            log.error("Could not check uploaded platform certificate {} against its profile", fileName, e);
            return List.of("The certificate could not be read for the specification check: " + e.getMessage());
        }
    }

    /**
     * Logs paccor's diagnostics of an uploaded file: its PEM blocks, and each attribute and extension with whether it
     * decoded.
     *
     * @param fileName the uploaded file's name
     * @param bytes    the file
     */
    private static void logDiagnostics(final String fileName, final byte[] bytes) {
        log.warn("Diagnostics of platform certificate file {}:{}{}", fileName, System.lineSeparator(),
                String.join(System.lineSeparator(), CertificateDiagnostics.inspect(bytes).lines()));
    }
}
