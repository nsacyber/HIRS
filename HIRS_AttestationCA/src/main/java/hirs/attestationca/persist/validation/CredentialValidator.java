package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.manager.ComponentAttributeRepository;
import hirs.attestationca.persist.entity.manager.ComponentResultRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.attestationca.persist.exceptions.SupplyChainValidatorException;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.cert.X509CertificateHolder;
import paccor.cert.PlatformCertificate;
import paccor.cert.PlatformCertificateHolders;
import paccor.crypto.TrustPathResult;
import paccor.validator.PlatformCertificateValidationService;
import paccor.validator.ValidityPolicy;

import java.io.IOException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static hirs.attestationca.persist.enums.AppraisalStatus.Status.ERROR;
import static hirs.attestationca.persist.enums.AppraisalStatus.Status.FAIL;
import static hirs.attestationca.persist.enums.AppraisalStatus.Status.PASS;

/**
 * Validator class responsible for validating certificates.
 */
@Slf4j
public class CredentialValidator extends SupplyChainCredentialValidator {

    /**
     * Checks if the endorsement credential is valid.
     *
     * @param ec            the endorsement credential to verify.
     * @param trustStore    trust store holding trusted certificates.
     * @param acceptExpired whether to accept expired and not yet valid certificates
     *                      as valid.
     * @return the result of the validation.
     */
    public static AppraisalStatus validateEndorsementCredential(final EndorsementCredential ec,
                                                                final KeyStore trustStore,
                                                                final boolean acceptExpired) {
        final String baseErrorMessage = "Can't validate endorsement credential attributes without ";
        String message;
        if (ec == null) {
            message = baseErrorMessage + "an endorsement credential";
            return new AppraisalStatus(FAIL, message);
        }
        if (trustStore == null) {
            message = baseErrorMessage + "a trust store";
            return new AppraisalStatus(FAIL, message);
        }

        boolean keyInStore = false;
        try {
            keyInStore = trustStore.size() < 1;
        } catch (KeyStoreException ksEx) {
            log.error(ksEx.getMessage());
        }

        if (keyInStore) {
            message = baseErrorMessage + "keys in the trust store";
            return new AppraisalStatus(FAIL, message);
        }

        try {
            X509Certificate verifiableCert = ec.getX509Certificate();

            // check validity period, currently acceptExpired will also accept not yet
            // valid certificates
            if (!acceptExpired) {
                verifiableCert.checkValidity();
            }

            TrustPathResult path = checkCertificatePath(verifiableCert, trustStore, !acceptExpired);
            if (path.ok()) {
                return new AppraisalStatus(PASS, ENDORSEMENT_VALID);
            } else {
                return new AppraisalStatus(FAIL, "Endorsement credential does not have a valid "
                        + "signature chain in the trust store: " + String.join(" ", path.issues()));
            }
        } catch (IOException e) {
            message = "Couldn't retrieve X509 certificate from endorsement credential";
            return new AppraisalStatus(ERROR, message + " " + e.getMessage());
        } catch (SupplyChainValidatorException e) {
            message = "An error occurred indicating the credential is not valid";
            return new AppraisalStatus(ERROR, message + " " + e.getMessage());
        } catch (CertificateExpiredException e) {
            message = "The endorsement credential is expired";
            return new AppraisalStatus(FAIL, message + " " + e.getMessage());
        } catch (CertificateNotYetValidException e) {
            message = "The endorsement credential is not yet valid";
            return new AppraisalStatus(FAIL, message + " " + e.getMessage());
        }
    }

    /**
     * Checks if the platform credential is valid. Components are checked elsewhere.
     *
     * @param pc            The platform credential to verify.
     * @param trustStore    trust store holding trusted certificates.
     * @param acceptExpired whether to accept expired certificates as valid.
     * @return The result of the validation.
     */
    public static AppraisalStatus validatePlatformCredential(final PlatformCredential pc,
                                                             final KeyStore trustStore,
                                                             final boolean acceptExpired) {
        final String baseErrorMessage = "Can't validate platform credential without ";
        String message;
        if (pc == null) {
            message = baseErrorMessage + "a platform credential";
            return new AppraisalStatus(FAIL, message);
        }
        List<X509CertificateHolder> certificates;
        try {
            if (trustStore == null || trustStore.size() == 0) {
                message = baseErrorMessage + "an Issuer Cert in the Trust Store";
                return new AppraisalStatus(FAIL, message);
            }
            certificates = trustStoreCertificates(trustStore);
        } catch (KeyStoreException | SupplyChainValidatorException e) {
            message = baseErrorMessage + "an initialized trust store";
            return new AppraisalStatus(FAIL, message);
        }

        PlatformCertificateValidationService.Result result;
        try {
            result = PlatformCertificateValidationService.builder()
                    .issuerCandidates(certificates)
                    .trustAnchors(selfSigned(certificates))
                    .skipComponentValidation(true)
                    .validityPolicy(validityPolicy(acceptExpired))
                    .build()
                    .validateDetailed(pc.getPlatformCertificate());
        } catch (IOException e) {
            message = "Could not read the platform credential";
            log.error(message, e);
            return new AppraisalStatus(FAIL, message + " " + e.getMessage());
        }
        if (result.report().ok()) {
            log.debug(PLATFORM_VALID);
            return new AppraisalStatus(PASS, PLATFORM_VALID);
        }
        message = String.format("Platform credential failed verification%n%s", String.join("\n", result.issues()));
        log.debug(message);
        return new AppraisalStatus(FAIL, message);
    }

    /**
     * paccor's validity policy for the ACA's validity enforcement policy.
     *
     * @param acceptExpired whether expired certificates are accepted
     * @return the validity policy
     */
    static ValidityPolicy validityPolicy(final boolean acceptExpired) {
        return acceptExpired ? ValidityPolicy.IGNORED : ValidityPolicy.ENFORCED;
    }

    /**
     * The self-signed certificates among the given ones. The trust anchors of a trust store.
     *
     * @param certificates the certificates
     * @return the self-signed ones
     */
    static List<X509CertificateHolder> selfSigned(final List<X509CertificateHolder> certificates) {
        return certificates.stream()
                .filter(certificate -> certificate.getSubject().equals(certificate.getIssuer()))
                .toList();
    }

    /**
     * Checks if the platform credential's attributes (and components) are valid. See
     * {@link PlatformAttributeValidator#validate} for how paccor compares them and what passes.
     *
     * @param base                         the base or rebase platform credential
     * @param deltas                       the delta platform credentials of the chain, possibly empty
     * @param deviceInfoReport             the device's report, with its hardware and paccor output
     * @param endorsementCredential        the endorsement credential from the same identity request
     * @param caCertificates               CA certificates that may have issued the chain's certificates
     * @param componentResultRepository    the certificates' component results
     * @param componentAttributeRepository where to save the attribute results
     * @param provisionSessionId           this provisioning session
     * @param policy                       the attribute validation policy
     * @return the result of the validation
     * @throws IOException if a platform credential cannot be read
     */
    public static AppraisalStatus validatePlatformCredentialAttributes(
            final PlatformCredential base,
            final Collection<PlatformCredential> deltas,
            final DeviceInfoReport deviceInfoReport,
            final EndorsementCredential endorsementCredential,
            final List<X509CertificateHolder> caCertificates,
            final ComponentResultRepository componentResultRepository,
            final ComponentAttributeRepository componentAttributeRepository,
            final UUID provisionSessionId,
            final PlatformAttributeValidator.Policy policy) throws IOException {
        final String baseErrorMessage = "Can't validate platform credential attributes without ";
        String message;
        if (base == null) {
            message = baseErrorMessage + "a platform credential";
            return new AppraisalStatus(FAIL, message);
        }

        if (deviceInfoReport == null) {
            message = baseErrorMessage + "a device info report";
            return new AppraisalStatus(FAIL, message);
        }

        if (endorsementCredential == null) {
            message = baseErrorMessage + "an endorsement credential";
            return new AppraisalStatus(FAIL, message);
        }

        // Quick, early check that the chain references the endorsement credential.
        Collection<PlatformCredential> chain = Optional.ofNullable(deltas).orElse(List.of());
        if (Stream.concat(Stream.of(base), chain.stream()).noneMatch(pc -> isBoundTo(pc, endorsementCredential))) {
            message = "No Platform Credential of the chain references the Endorsement Credential in its holder, "
                    + "cryptographic anchors or Targeting Information";
            return new AppraisalStatus(FAIL, message);
        }

        for (PlatformCredential pc : chain) {
            if (!base.getPlatformSerial().equals(pc.getPlatformSerial())) {
                message = String.format("Base and Delta platform serial numbers do not match (%s != %s)",
                        pc.getPlatformSerial(), base.getPlatformSerial());
                log.error(message);
                return new AppraisalStatus(FAIL, message);
            }
            // none of the deltas should have the serial number of the base
            if (!pc.isPlatformBase() && base.getSerialNumber().equals(pc.getSerialNumber())) {
                message = String.format("Delta Certificate with same serial number as base. (%s)",
                        pc.getSerialNumber());
                log.error(message);
                return new AppraisalStatus(FAIL, message);
            }
            if (!pc.isPlatformBase() && !linkedToChain(pc, base, chain)) {
                message = String.format("Delta Certificate (%s) does not build on the base or another delta "
                        + "in the chain", pc.getSerialNumber());
                log.error(message);
                return new AppraisalStatus(FAIL, message);
            }
        }

        return PlatformAttributeValidator.validate(base, chain, deviceInfoReport,
                Optional.ofNullable(caCertificates).orElse(List.of()), componentResultRepository,
                componentAttributeRepository, provisionSessionId, policy);
    }

    /**
     * Whether the platform credential references the endorsement credential: an attribute certificate's holder, or
     * its cryptographic anchors or Targeting Information.
     *
     * @param platformCredential    the platform credential
     * @param endorsementCredential the endorsement credential
     * @return true if the platform certificate is bound to the endorsement key certificate. Otherwise, false.
     */
    private static boolean isBoundTo(final PlatformCredential platformCredential,
                                     final EndorsementCredential endorsementCredential) {
        try {
            return platformCredential.isBoundTo(endorsementCredential);
        } catch (IOException e) {
            log.error("Could not compare the platform credential with the endorsement credential", e);
            return false;
        }
    }

    /**
     * Whether a delta builds on the base or on another delta of the chain.
     *
     * @param delta  the delta platform credential
     * @param base   the base (or rebase) platform credential
     * @param chain  every delta in the chain
     * @return true if the delta is linked to the base or another delta
     */
    private static boolean linkedToChain(final PlatformCredential delta, final PlatformCredential base,
                                         final Collection<PlatformCredential> chain) {
        try {
            PlatformCertificate deltaCertificate = delta.getPlatformCertificate();
            List<PlatformCredential> anchors = new ArrayList<>(chain);
            anchors.remove(delta);
            anchors.add(0, base);
            for (PlatformCredential anchor : anchors) {
                if (PlatformCertificateHolders.holderConsistent(deltaCertificate, anchor.getPlatformCertificate())) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            log.error("Could not read a platform credential of the delta chain", e);
            return false;
        }
    }
}
