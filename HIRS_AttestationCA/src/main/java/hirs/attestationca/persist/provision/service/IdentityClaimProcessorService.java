package hirs.attestationca.persist.provision.service;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import hirs.attestationca.configuration.provisionerTpm2.ProvisionerTpm2;
import hirs.attestationca.persist.entity.manager.PolicyRepository;
import hirs.attestationca.persist.entity.tpm.TPM2ProvisionerState;
import hirs.attestationca.persist.entity.userdefined.Device;
import hirs.attestationca.persist.entity.userdefined.PolicySettings;
import hirs.attestationca.persist.entity.userdefined.SupplyChainValidationSummary;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.attestationca.persist.provision.helper.LdevidCertification;
import hirs.attestationca.persist.provision.helper.ParsedTpmPublic;
import hirs.attestationca.persist.provision.helper.ProvisionUtils;
import hirs.attestationca.persist.provision.helper.TpmMakeCredentialHelper;
import hirs.attestationca.persist.provision.helper.TpmMakeCredentialHelper.TpmCredential;
import hirs.attestationca.persist.provision.helper.TpmObjectAttributes;
import hirs.attestationca.persist.provision.helper.TpmPublicHelper;
import hirs.attestationca.persist.validation.SupplyChainValidationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.PublicKey;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Service class responsible for processing the Provisioner's Identity Claim.
 */
@Service
@Slf4j
public class IdentityClaimProcessorService {
    /**
     * Number of bytes to include in the TPM2.0 nonce.
     */
    public static final int NONCE_LENGTH = 20;
    private static final String PCR_QUOTE_MASK = "0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23";

    private final SupplyChainValidationService supplyChainValidationService;
    private final CredentialManagementService credentialManagementService;
    private final DeviceInfoProcessorService deviceInfoProcessorService;
    private final Tpm2ProvisionerStateService tpm2ProvisionerStateService;
    private final PolicyRepository policyRepository;

    /**
     * Constructor.
     *
     * @param supplyChainValidationService supply chain validation service
     * @param credentialManagementService  certificate processor service
     * @param deviceInfoProcessorService   device info processor service
     * @param tpm2ProvisionerStateService  tpm2 provisioner state service
     * @param policyRepository             policy repository
     */
    @Autowired
    public IdentityClaimProcessorService(
            final SupplyChainValidationService supplyChainValidationService,
            final CredentialManagementService credentialManagementService,
            final DeviceInfoProcessorService deviceInfoProcessorService,
            final Tpm2ProvisionerStateService tpm2ProvisionerStateService,
            final PolicyRepository policyRepository) {
        this.supplyChainValidationService = supplyChainValidationService;
        this.credentialManagementService = credentialManagementService;
        this.deviceInfoProcessorService = deviceInfoProcessorService;
        this.tpm2ProvisionerStateService = tpm2ProvisionerStateService;
        this.policyRepository = policyRepository;
    }

    /**
     * Basic implementation of the ACA processIdentityClaimTpm2 method. Parses the identity claim,
     * stores the device info, performs supply chain validation, generates a nonce,
     * and wraps that nonce with the make credential process before returning it to the client.
     * attCert.setPcrValues(pcrValues);
     *
     * @param identityClaimByteArray the request to process, cannot be null
     * @return an identity claim response for the specified request containing a wrapped blob
     */
    public byte[] processIdentityClaimTpm2(final byte[] identityClaimByteArray) {
        log.info("Identity Claim has been received and is ready to be processed");

        if (ArrayUtils.isEmpty(identityClaimByteArray)) {
            final String errorMsg = "The IdentityClaim sent by the client cannot be null or empty.";
            log.error(errorMsg);
            throw new IllegalArgumentException(errorMsg);
        }

        final PolicySettings policySettings = policyRepository.findByName("Default");

        // attempt to deserialize Protobuf Identity Claim
        ProvisionerTpm2.IdentityClaim identityClaim = ProvisionUtils.parseIdentityClaim(identityClaimByteArray);

        String identityClaimJsonString = "";
        try {
            identityClaimJsonString = JsonFormat.printer().print(identityClaim);
        } catch (InvalidProtocolBufferException exception) {
            log.error("Identity claim could not be parsed properly into a json string");
        }

        // parse the EK Public key from the IdentityClaim
        ParsedTpmPublic ekPub;
        try {
            ekPub = TpmPublicHelper.parseTpmPublicArea(identityClaim.getEkPublicArea().toByteArray());
        } catch (Exception e) {
            log.error("Could not parse EK pub: {}", e.getMessage());
            throw new IllegalStateException(e.getMessage());
        }

        AppraisalStatus.Status validationResult = AppraisalStatus.Status.FAIL;

        try {
            validationResult = doSupplyChainValidation(identityClaim, ekPub.publicKey());
        } catch (Exception ex) {
            log.error(ex.getMessage());
        }

        TpmCredential tpmCredential = new TpmCredential(ByteString.empty(), ByteString.empty());

        ParsedTpmPublic akPub = null;
        Optional<String> keyRefusal = Optional.empty();
        if (validationResult == AppraisalStatus.Status.PASS) {
            try {
                akPub = TpmPublicHelper.parseTpmPublicArea(identityClaim.getAkPublicArea().toByteArray());
            } catch (Exception e) {
                log.error("Could not parse AK pub: {}", e.getMessage());
                throw new IllegalStateException(e.getMessage());
            }
            keyRefusal = checkIdentityClaimKeys(identityClaim, akPub);
        }

        if (validationResult == AppraisalStatus.Status.PASS && keyRefusal.isEmpty()) {
            byte[] nonce = ProvisionUtils.generateRandomBytes(NONCE_LENGTH);
            tpmCredential = TpmMakeCredentialHelper.makeCredential(ekPub, akPub, nonce);

            String pcrQuoteMask = PCR_QUOTE_MASK;

            Optional<ProvisionerTpm2.VerificationChallenge> ldevidChallenge =
                    LdevidCertification.challenge(identityClaim);
            byte[] certifyNonce = ldevidChallenge.map(challenge -> challenge.getCertify().getNonce().toByteArray())
                    .orElse(null);

            log.info("Persisting identity claim of length: {}", identityClaimByteArray.length);

            tpm2ProvisionerStateService.saveTPM2ProvisionerState(
                    new TPM2ProvisionerState(nonce, identityClaimByteArray, certifyNonce));

            if (policySettings.isIgnoreImaEnabled()) {
                pcrQuoteMask = PCR_QUOTE_MASK.replace("10,", "");
            }

            // Package response
            ProvisionerTpm2.IdentityClaimResponse.Builder responseBuilder
                    = ProvisionerTpm2.IdentityClaimResponse.newBuilder()
                    .setCredentialBlob(tpmCredential.credentialBlobTpm2b()).setPcrMask(pcrQuoteMask)
                    .setStatus(ProvisionerTpm2.ResponseStatus.PASS)
                    .setEncryptedSecret(tpmCredential.secretTpm2b());
            ldevidChallenge.ifPresent(responseBuilder::addChallenge);
            ProvisionerTpm2.IdentityClaimResponse identityClaimResponse = responseBuilder.build();

            String identityClaimResponseJsonStringAfterSuccess = "";
            try {
                identityClaimResponseJsonStringAfterSuccess =
                        JsonFormat.printer().print(identityClaimResponse);
            } catch (InvalidProtocolBufferException exception) {
                log.error("Identity claim response after a successful validation "
                        + "could not be parsed properly into a json string");
            }

            if (!policySettings.isSaveProtobufToLogNeverEnabled()
                    && policySettings.isSaveProtobufToLogAlwaysEnabled()) {

                log.info("----------------- Start Of Protobuf Logging Of Identity Claim/Response "
                        + " After Successful Validation -----------------");

                log.info("Identity Claim object received after a "
                        + "successful validation: {}", identityClaimJsonString.isEmpty()
                        ? identityClaim : identityClaimJsonString);

                log.info("Identity Claim Response object after a "
                        + "successful validation: {}", identityClaimResponseJsonStringAfterSuccess.isEmpty()
                        ? identityClaimResponse : identityClaimResponseJsonStringAfterSuccess);

                log.info("----------------- End Of Protobuf Logging Of Identity Claim/Response "
                        + " After Successful Validation -----------------");
            }

            return identityClaimResponse.toByteArray();
        } else {
            if (keyRefusal.isPresent()) {
                log.error(keyRefusal.get());
            } else {
                log.error("Supply chain validation did not succeed. Result is: {}", validationResult);
            }
            // empty response
            ProvisionerTpm2.IdentityClaimResponse.Builder failedResponse
                    = ProvisionerTpm2.IdentityClaimResponse.newBuilder()
                    .setCredentialBlob(tpmCredential.credentialBlobTpm2b())
                    .setStatus(ProvisionerTpm2.ResponseStatus.FAIL)
                    .setEncryptedSecret(tpmCredential.secretTpm2b());
            keyRefusal.ifPresent(failedResponse::setStatusDetails);
            ProvisionerTpm2.IdentityClaimResponse identityClaimResponse = failedResponse.build();

            String identityClaimResponseJsonStringAfterFailure = "";
            try {
                identityClaimResponseJsonStringAfterFailure =
                        JsonFormat.printer().print(identityClaimResponse);
            } catch (InvalidProtocolBufferException exception) {
                log.error("Identity claim response after a failed validation "
                        + "could not be parsed properly into a json string");
            }

            if (!policySettings.isSaveProtobufToLogNeverEnabled()
                    && (policySettings.isSaveProtobufToLogAlwaysEnabled()
                    || policySettings.isSaveProtobufToLogOnFailedValEnabled())) {
                log.info("----------------- Start Of Protobuf Logging Of Identity Claim/Response "
                        + " After Failed Validation -----------------");

                log.info("Identity Claim object received after a "
                        + "failed validation: {}", identityClaimJsonString.isEmpty()
                        ? identityClaim : identityClaimJsonString);

                log.info("Identity Claim Response object after a "
                        + "failed validation: {}", identityClaimResponseJsonStringAfterFailure.isEmpty()
                        ? identityClaimResponse : identityClaimResponseJsonStringAfterFailure);

                log.info("----------------- End Of Protobuf Logging Of Identity Claim/Response "
                        + " After Failed Validation -----------------");
            }

            return identityClaimResponse.toByteArray();
        }
    }

    /**
     * Check AK and LDevID have expected parameters or attributes.
     * @param identityClaim the identity claim
     * @param akPub         the parsed AK public area
     * @return why a key is refused, or empty if both are acceptable
     */
    private static Optional<String> checkIdentityClaimKeys(final ProvisionerTpm2.IdentityClaim identityClaim,
                                                           final ParsedTpmPublic akPub) {
        Optional<String> akRefusal = TpmObjectAttributes.checkAttestationKey(akPub);
        if (akRefusal.isPresent() || !identityClaim.hasLdevidPublicArea()) {
            return akRefusal;
        }
        try {
            return TpmObjectAttributes.checkDeviceIdentityKey(
                    TpmPublicHelper.parseTpmPublicArea(identityClaim.getLdevidPublicArea().toByteArray()));
        } catch (IOException e) {
            return Optional.of("The LDevID public area could not be parsed: " + e.getMessage());
        }
    }

    /**
     * Performs supply chain validation.
     *
     * @param identityClaim the identity claim
     * @param ekPublicKey   the public endorsement key
     * @return the {@link AppraisalStatus} of the supply chain validation
     */
    private AppraisalStatus.Status doSupplyChainValidation(final ProvisionerTpm2.IdentityClaim identityClaim,
                                                           final PublicKey ekPublicKey) throws IOException {

        // Find an endorsement credential to validate
        EndorsementCredential endorsementCredential =
                credentialManagementService.parseEcFromIdentityClaim(identityClaim, ekPublicKey);

        // Find platform credentials to validate
        List<PlatformCredential> platformCredentials =
                credentialManagementService.parsePcsFromIdentityClaim(identityClaim, endorsementCredential);

        // Parse and store the device info
        Device device = deviceInfoProcessorService.processDeviceInfo(identityClaim);

        // Parse and store the device components
        DeviceInfoReport deviceInfo = Objects.requireNonNull(device.getDeviceInfo());
        deviceInfoProcessorService.processDeviceComponents(
                deviceInfo.getNetworkInfo().getHostname(),
                identityClaim.getPaccorOutput());

        // Store the platform certificates' components
        credentialManagementService.saveOrUpdatePlatformCertificateComponents(platformCredentials);

        // Perform supply chain validation
        SupplyChainValidationSummary summary = supplyChainValidationService.validateSupplyChain(
                endorsementCredential, platformCredentials, device, identityClaim.getPaccorOutput());
        device.setSummaryId(summary.getId().toString());

        // Update the validation result in the device and update the updated device in the database
        AppraisalStatus.Status validationResult = summary.getOverallValidationResult();
        device.setSupplyChainValidationStatus(validationResult);
        deviceInfoProcessorService.saveOrUpdateDevice(device);

        return validationResult;
    }
}
