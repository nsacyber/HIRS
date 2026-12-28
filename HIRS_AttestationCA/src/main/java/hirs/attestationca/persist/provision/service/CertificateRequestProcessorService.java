package hirs.attestationca.persist.provision.service;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import hirs.attestationca.configuration.provisionerTpm2.ProvisionerTpm2;
import hirs.attestationca.persist.entity.manager.DeviceRepository;
import hirs.attestationca.persist.entity.manager.PolicyRepository;
import hirs.attestationca.persist.entity.tpm.TPM2ProvisionerState;
import hirs.attestationca.persist.entity.userdefined.Device;
import hirs.attestationca.persist.entity.userdefined.PolicySettings;
import hirs.attestationca.persist.entity.userdefined.SupplyChainValidationSummary;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.info.TPMInfo;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.attestationca.persist.exceptions.CertificateProcessingException;
import hirs.attestationca.persist.provision.helper.IssuedCertificateAttributeHelper;
import hirs.attestationca.persist.provision.helper.LdevidCertification;
import hirs.attestationca.persist.provision.helper.ParsedTpmPublic;
import hirs.attestationca.persist.provision.helper.ProvisionUtils;
import hirs.attestationca.persist.provision.helper.TpmPublicHelper;
import hirs.attestationca.persist.validation.SupplyChainValidationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.jcajce.interfaces.MLDSAPrivateKey;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Service class responsible for processing the Provisioner's Certificate Request.
 */
@Service
@Slf4j
public class CertificateRequestProcessorService {
    private final SupplyChainValidationService supplyChainValidationService;
    private final CredentialManagementService credentialManagementService;
    private final Tpm2ProvisionerStateService tpm2ProvisionerStateService;
    private final DeviceRepository deviceRepository;
    private final PolicyRepository policyRepository;
    private final X509Certificate acaCertificate;
    private final int certificateValidityInDays;
    private final PrivateKey privateKey;
    private static final int CERT_SERIAL_SIZE = 159;
    private static final int MIN_CERT_SERIAL_BITS = 64;

    /**
     * Constructor.
     *
     * @param supplyChainValidationService object that is used to run provisioning
     * @param credentialManagementService  credential management service
     * @param tpm2ProvisionerStateService  tpm2 provisioner state service
     * @param deviceRepository             database connector for Devices.
     * @param policyRepository             db connector for policies.
     * @param privateKey                   private key used for communication authentication
     * @param acaCertificate               object used to create credential
     * @param certificateValidityInDays    int for the time in which a certificate is valid.
     */
    @Autowired
    public CertificateRequestProcessorService(final SupplyChainValidationService supplyChainValidationService,
                                              final CredentialManagementService credentialManagementService,
                                              final Tpm2ProvisionerStateService tpm2ProvisionerStateService,
                                              final DeviceRepository deviceRepository,
                                              final PolicyRepository policyRepository,
                                              final PrivateKey privateKey,
                                              @Qualifier("leafACACert") final X509Certificate acaCertificate,
                                              @Value("${aca.certificates.validity}") final int certificateValidityInDays
    ) {
        this.credentialManagementService = credentialManagementService;
        this.tpm2ProvisionerStateService = tpm2ProvisionerStateService;
        this.certificateValidityInDays = certificateValidityInDays;
        this.supplyChainValidationService = supplyChainValidationService;
        this.deviceRepository = deviceRepository;
        this.acaCertificate = acaCertificate;
        this.policyRepository = policyRepository;
        this.privateKey = normalizeSigningKey(privateKey);
    }

    /**
     * Retrieves the byte array representation of the ACA certificate public key.
     *
     * @return byte array representation of the ACA certificate public key
     */
    public byte[] getLeafACACertificatePublicKey() {
        return acaCertificate.getPublicKey().getEncoded();
    }

    /**
     * Basic implementation of the ACA processCertificateRequest method. Parses the nonce, validates its correctness,
     * generates the signed, public attestation certificate, stores it, and returns it to the client.
     *
     * @param certificateRequestByteArray request containing nonce from earlier identity claim handshake
     * @return a certificateResponse containing the signed certificate
     */
    public byte[] processCertificateRequest(final byte[] certificateRequestByteArray) {
        log.info("Certificate Request has been received and is ready to be processed");

        if (ArrayUtils.isEmpty(certificateRequestByteArray)) {
            final String errorMsg = "The CertificateRequest sent by the client cannot be null or empty.";
            log.error(errorMsg);
            throw new IllegalArgumentException(errorMsg);
        }

        final PolicySettings policySettings = policyRepository.findByName("Default");

        // attempt to deserialize Protobuf CertificateRequest
        ProvisionerTpm2.CertificateRequest certificateRequest;
        try {
            certificateRequest = ProvisionerTpm2.CertificateRequest.parseFrom(certificateRequestByteArray);
        } catch (InvalidProtocolBufferException ipbe) {
            final String errorMsg = "Could not deserialize Protobuf Certificate Request object.";
            log.error(errorMsg);
            throw new CertificateProcessingException(errorMsg, ipbe);
        }

        String certificateRequestJsonString = "";
        try {
            certificateRequestJsonString = JsonFormat.printer().print(certificateRequest);
        } catch (InvalidProtocolBufferException exception) {
            log.error("Certificate request could not be parsed properly into a JSON string");
        }

        // attempt to retrieve provisioner state based on nonce in request
        TPM2ProvisionerState tpm2ProvisionerState = getTpm2ProvisionerState(certificateRequest);

        if (tpm2ProvisionerState != null) {
            // Parse Identity Claim to gather necessary components
            ProvisionerTpm2.IdentityClaim identityClaim =
                    ProvisionUtils.parseIdentityClaim(tpm2ProvisionerState.getIdentityClaim());

            // Get endorsement public key
            ParsedTpmPublic ekPub;
            try {
                ekPub = TpmPublicHelper.parseTpmPublicArea(identityClaim.getEkPublicArea().toByteArray());
            } catch (Exception e) {
                log.error("Could not parse EK pub: {}", e.getMessage());
                throw new IllegalStateException(e.getMessage());
            }

            // Get attestation public key
            ParsedTpmPublic akPub;
            try {
                akPub = TpmPublicHelper.parseTpmPublicArea(identityClaim.getAkPublicArea().toByteArray());
            } catch (Exception e) {
                log.error("Could not parse AK pub: {}", e.getMessage());
                throw new IllegalStateException(e.getMessage());
            }

            // Get LDevID public key if it exists
            ParsedTpmPublic ldevidPub = null;
            if (identityClaim.hasLdevidPublicArea()) {
                try {
                    ldevidPub = TpmPublicHelper.parseTpmPublicArea(identityClaim.getLdevidPublicArea().toByteArray());
                } catch (Exception e) {
                    log.error("Could not parse LDevID pub: {}", e.getMessage());
                    throw new IllegalStateException(e.getMessage());
                }
                // An LDevID certificate asserts the key's TPM residency, so it is issued only with the proof
                Optional<String> notResident = LdevidCertification.verify(identityClaim, certificateRequest,
                        tpm2ProvisionerState.getCertifyNonce(), akPub, ldevidPub);
                if (notResident.isPresent()) {
                    log.warn("No LDevID certificate is issued: {}", notResident.get());
                    ldevidPub = null;
                }
            }

            // Get Endorsement Credential if it exists or was uploaded
            EndorsementCredential endorsementCredential =
                    credentialManagementService.parseEcFromIdentityClaim(identityClaim, ekPub.publicKey());

            // Get Platform Credentials if they exist or were uploaded
            List<PlatformCredential> platformCredentials =
                    credentialManagementService.parsePcsFromIdentityClaim(identityClaim,
                            endorsementCredential);

            // Get the device associated with the identity claim. Update the device if the cert request quote exists.
            Device device = retrieveDeviceWithUpdatedTPMInfo(certificateRequest, identityClaim);

            AppraisalStatus.Status validationResult = doQuoteValidation(device);

            if (validationResult == AppraisalStatus.Status.PASS) {
                // Create signed, attestation certificate
                X509Certificate attestationCertificate = generateCredential(akPub.publicKey(), true,
                        endorsementCredential, ekPub.publicKey(), platformCredentials, acaCertificate);

                if (ldevidPub != null) {
                    // Create signed LDevID certificate
                    X509Certificate ldevidCertificate = generateCredential(ldevidPub.publicKey(), false,
                            endorsementCredential, ekPub.publicKey(), platformCredentials, acaCertificate);
                    byte[] derEncodedAttestationCertificate = ProvisionUtils.getDerEncodedCertificate(
                            attestationCertificate);
                    byte[] derEncodedLdevidCertificate = ProvisionUtils.getDerEncodedCertificate(
                            ldevidCertificate);
                    String pemEncodedAttestationCertificate = ProvisionUtils.getPemEncodedCertificate(
                            attestationCertificate);
                    String pemEncodedLdevidCertificate = ProvisionUtils.getPemEncodedCertificate(
                            ldevidCertificate);

                    // We validated the nonce and made use of the identity claim so state can be deleted
                    tpm2ProvisionerStateService.deleteTPM2ProvisionerState(tpm2ProvisionerState);

                    boolean generateAtt =
                            credentialManagementService.saveAttestationCertificate(derEncodedAttestationCertificate,
                                    endorsementCredential, platformCredentials, device, false);

                    boolean generateLDevID =
                            credentialManagementService.saveAttestationCertificate(derEncodedLdevidCertificate,
                                    endorsementCredential, platformCredentials, device, true);

                    ProvisionerTpm2.CertificateResponse.Builder certificateResponseBuilder =
                            ProvisionerTpm2.CertificateResponse.newBuilder()
                                    .setStatus(ProvisionerTpm2.ResponseStatus.PASS);

                    if (generateAtt) {
                        certificateResponseBuilder =
                                certificateResponseBuilder.setCertificate(pemEncodedAttestationCertificate);
                    }

                    if (generateLDevID) {
                        certificateResponseBuilder =
                                certificateResponseBuilder.setLdevidCertificate(pemEncodedLdevidCertificate);
                    }
                    ProvisionerTpm2.CertificateResponse certificateResponse = certificateResponseBuilder.build();

                    String certResponseJsonStringAfterSuccess = "";
                    try {
                        certResponseJsonStringAfterSuccess = JsonFormat.printer().print(certificateResponse);
                    } catch (InvalidProtocolBufferException exception) {
                        log.error("Certificate response object after a successful validation, "
                                + "assuming the LDevId public key exists, could not be parsed "
                                + "properly into a JSON string");
                    }

                    if (!policySettings.isSaveProtobufToLogNeverEnabled()
                            && policySettings.isSaveProtobufToLogAlwaysEnabled()) {
                        log.info("------------- Start Of Protobuf Logging Of Certificate Request/Response "
                                + "After Successful Validation (LDevId public key does exist) "
                                + "-------------");

                        log.info("Certificate request object received after a successful validation "
                                        + " and if the LDevID public key exists {}",
                                certificateRequestJsonString.isEmpty()
                                        ? certificateRequest : certificateRequestJsonString);

                        log.info("Certificate Response "
                                + "object after a successful validation and if the LDevID "
                                + "public key exists : {}", certResponseJsonStringAfterSuccess.isEmpty()
                                ? certificateResponse : certResponseJsonStringAfterSuccess);

                        log.info("------------- End Of Protobuf Logging Of Certificate Request/Response "
                                + "After Successful Validation (LDevId public key does exist) "
                                + "-------------");
                    }

                    return certificateResponse.toByteArray();
                } else {
                    byte[] derEncodedAttestationCertificate = ProvisionUtils.getDerEncodedCertificate(
                            attestationCertificate);
                    String pemEncodedAttestationCertificate = ProvisionUtils.getPemEncodedCertificate(
                            attestationCertificate);

                    // We validated the nonce and made use of the identity claim so state can be deleted
                    tpm2ProvisionerStateService.deleteTPM2ProvisionerState(tpm2ProvisionerState);

                    ProvisionerTpm2.CertificateResponse.Builder certificateResponseBuilder =
                            ProvisionerTpm2.CertificateResponse.
                                    newBuilder().setStatus(ProvisionerTpm2.ResponseStatus.PASS);

                    boolean generateAtt = credentialManagementService.saveAttestationCertificate(
                            derEncodedAttestationCertificate,
                            endorsementCredential, platformCredentials, device, false);

                    if (generateAtt) {
                        certificateResponseBuilder =
                                certificateResponseBuilder.setCertificate(pemEncodedAttestationCertificate);
                    }
                    ProvisionerTpm2.CertificateResponse certificateResponse =
                            certificateResponseBuilder.build();

                    String certResponseJsonStringAfterSuccess = "";
                    try {
                        certResponseJsonStringAfterSuccess = JsonFormat.printer().print(certificateResponse);
                    } catch (InvalidProtocolBufferException exception) {
                        log.error("Certificate response object after a successful validation, "
                                + "assuming the LDevId public key does not exist, could not be parsed "
                                + "properly into a JSON string");
                    }

                    if (!policySettings.isSaveProtobufToLogNeverEnabled()
                            && policySettings.isSaveProtobufToLogAlwaysEnabled()) {

                        log.info("------------- Start Of Protobuf Logging Of Certificate Request/Response "
                                + "After Successful Validation (LDevId public key does not exist) "
                                + "-------------");

                        log.info("Certificate request object received after a successful validation "
                                        + " and if the LDevID public key does not exist {}",
                                certificateRequestJsonString.isEmpty()
                                        ? certificateRequest : certificateRequestJsonString);

                        log.info("Certificate Request Response "
                                        + "object after a successful validation and if the LDevID "
                                        + "public key does not exist : {}",
                                certResponseJsonStringAfterSuccess.isEmpty()
                                        ? certificateResponse : certResponseJsonStringAfterSuccess);

                        log.info("------------- End Of Protobuf Logging Of Certificate Request/Response "
                                + "After Successful Validation (LDevId public key does not exist) "
                                + "-------------");
                    }
                    return certificateResponse.toByteArray();
                }
            } else {
                log.error("Supply chain validation did not succeed. Firmware Quote Validation failed."
                        + " Result is: {}", validationResult);

                ProvisionerTpm2.CertificateResponse certificateResponse = ProvisionerTpm2.CertificateResponse
                        .newBuilder()
                        .setStatus(ProvisionerTpm2.ResponseStatus.FAIL)
                        .build();

                String certResponseJsonStringAfterFailure = "";
                try {
                    certResponseJsonStringAfterFailure = JsonFormat.printer().print(certificateResponse);
                } catch (InvalidProtocolBufferException exception) {
                    log.error("Certificate response object after a failed validation could not be parsed"
                            + " properly into a JSON string");
                }

                if (!policySettings.isSaveProtobufToLogNeverEnabled()
                        && (policySettings.isSaveProtobufToLogAlwaysEnabled()
                        || policySettings.isSaveProtobufToLogOnFailedValEnabled())) {
                    log.info("------------- Start Of Protobuf Log Of Certificate Request/Response"
                            + " After Failed Validation -------------");

                    log.info("Certificate request object received after a failed validation:"
                            + " {}", certificateRequest);
                    log.info("Certificate Request Response object after a failed validation: {}",
                            certResponseJsonStringAfterFailure.isEmpty()
                                    ? certificateResponse : certResponseJsonStringAfterFailure);

                    log.info("------------- End Of Protobuf Log Of Certificate Request/Response"
                            + " After Failed Validation -------------");
                }

                return certificateResponse.toByteArray();
            }
        } else {
            if (!policySettings.isSaveProtobufToLogNeverEnabled()
                    && (policySettings.isSaveProtobufToLogAlwaysEnabled()
                    || policySettings.isSaveProtobufToLogOnFailedValEnabled())) {
                log.info("------------- Start Of Protobuf Log Of Certificate Request After Failed "
                        + "Validation (Invalid Nonce) -------------");

                log.error("Could not process credential request. Invalid nonce provided: {}",
                        certificateRequestJsonString.isEmpty() ? certificateRequest : certificateRequestJsonString);

                log.info("------------- End Of Protobuf Log Of Certificate Request After Failed "
                        + "Validation (Invalid Nonce) -------------");
            }
            throw new CertificateProcessingException("Invalid nonce given in request by client.");
        }
    }

    /**
     * Helper method that retrieves a {@link Device} object from the Identity Claim and updates the {@link Device}
     * object TPM info if the certificate request's nonce is present.
     *
     * @param certificateRequest certificate request
     * @param identityClaim      identity claim
     * @return a {@link Device} object
     */
    private Device retrieveDeviceWithUpdatedTPMInfo(final ProvisionerTpm2.CertificateRequest certificateRequest,
                                                    final ProvisionerTpm2.IdentityClaim identityClaim) {
        final String deviceName = identityClaim.getDv().getNw().getHostname();
        Device device = deviceRepository.findByName(deviceName);

        // Parse through the Provisioner supplied TPM Quote and pcr values. These fields are optional.
        if (!certificateRequest.getQuote().isEmpty()) {
            DeviceInfoReport deviceInfoReport = Objects.requireNonNull(device.getDeviceInfo());

            TPMInfo savedInfo = deviceInfoReport.getTpmInfo();
            TPMInfo tpmInfo = new TPMInfo(savedInfo.getTpmMake(),
                    savedInfo.getTpmVersionMajor(),
                    savedInfo.getTpmVersionMinor(),
                    savedInfo.getTpmVersionRevMajor(),
                    savedInfo.getTpmVersionRevMinor(),
                    savedInfo.getPcrValues(),
                    ProvisionUtils.parseTPMQuoteHash(certificateRequest.getQuote().toStringUtf8())
                            .getBytes(StandardCharsets.UTF_8),
                    ProvisionUtils.parseTPMQuoteSignature(certificateRequest.getQuote().toStringUtf8())
                            .getBytes(StandardCharsets.UTF_8));

            DeviceInfoReport dvReport = new DeviceInfoReport(
                    deviceInfoReport.getNetworkInfo(),
                    deviceInfoReport.getOSInfo(),
                    deviceInfoReport.getFirmwareInfo(),
                    deviceInfoReport.getHardwareInfo(), tpmInfo,
                    identityClaim.getClientVersion());

            device.setDeviceInfo(dvReport);
            return deviceRepository.save(device);
        }

        return device;
    }

    /**
     * Helper method to unwrap the certificate request sent by the client and verify the
     * provided nonce.
     *
     * @param certificateRequest Client Certificate Request containing nonce to complete identity claim
     * @return the {@link TPM2ProvisionerState} if valid nonce provided / null, otherwise
     */
    private TPM2ProvisionerState getTpm2ProvisionerState(final ProvisionerTpm2.CertificateRequest certificateRequest) {
        if (certificateRequest.hasNonce()) {
            byte[] nonce = certificateRequest.getNonce().toByteArray();
            return tpm2ProvisionerStateService.getTPM2ProvisionerState(nonce);
        }
        return null;
    }

    /**
     * Performs supply chain validation for just the quote under Firmware validation.
     * Performed after main supply chain validation and a certificate request.
     *
     * @param device associated device to validate.
     * @return the {@link AppraisalStatus} of the supply chain validation
     */
    private AppraisalStatus.Status doQuoteValidation(final Device device) {
        log.info("Beginning Quote Validation...");
        // perform supply chain validation
        SupplyChainValidationSummary scvs = supplyChainValidationService.validateQuote(device);
        AppraisalStatus.Status validationResult;

        // either validation wasn't enabled or device already failed
        if (scvs == null) {
            // this will just allow for the certificate to be saved.
            validationResult = AppraisalStatus.Status.PASS;
        } else {
            device.setSummaryId(scvs.getId().toString());
            // update the validation result in the device
            validationResult = scvs.getOverallValidationResult();
            device.setSupplyChainValidationStatus(validationResult);
            deviceRepository.save(device);
        }

        return validationResult;
    }

    /**
     * Generates a credential using the specified public key.
     *
     * @param publicKey             non-null public key
     * @param attestationKey        true for the attestation key (a LAK certificate), false for the LDevID key
     * @param endorsementCredential the endorsement credential, possibly null
     * @param ekPublicKey           the TPM's endorsement public key
     * @param platformCredentials   the list of platform credentials
     * @param acaCertificate        object used to create credential
     * @return identity credential
     */
    private X509Certificate generateCredential(final PublicKey publicKey,
                                               final boolean attestationKey,
                                               final EndorsementCredential endorsementCredential,
                                               final PublicKey ekPublicKey,
                                               final List<PlatformCredential> platformCredentials,
                                               final X509Certificate acaCertificate) {
        try {
            // have the certificate expire in the configured number of days
            Calendar expiry = Calendar.getInstance();
            expiry.add(Calendar.DAY_OF_YEAR, certificateValidityInDays);

            X500Name issuer = new X509CertificateHolder(acaCertificate.getEncoded()).getSubject();
            Date notBefore = new Date();
            Date notAfter = expiry.getTime();
            // A unique, non-negative serial number of 64 to 160 bits (section 8.1)
            BigInteger serialNumber;
            do {
                serialNumber = new BigInteger(CERT_SERIAL_SIZE, new SecureRandom());
            } while (serialNumber.bitLength() < MIN_CERT_SERIAL_BITS);
            SubjectPublicKeyInfo subjectPublicKeyInfo = SubjectPublicKeyInfo.getInstance(publicKey.getEncoded());

            X500Name subject = IssuedCertificateAttributeHelper.buildSubject(platformCredentials);
            X509v3CertificateBuilder x509v3CertificateBuilder = new X509v3CertificateBuilder(issuer, serialNumber,
                    notBefore, notAfter, subject, subjectPublicKeyInfo);

            // The subjectAltName must be critical when the subject is empty (RFC 5280)
            x509v3CertificateBuilder.addExtension(Extension.subjectAlternativeName, subject.getRDNs().length == 0,
                    IssuedCertificateAttributeHelper.buildSubjectAlternativeName(endorsementCredential, ekPublicKey));

            Extension authKeyIdentifier = IssuedCertificateAttributeHelper.buildAuthorityKeyIdentifier(acaCertificate);
            if (authKeyIdentifier != null) {
                x509v3CertificateBuilder.addExtension(authKeyIdentifier);
            }
            x509v3CertificateBuilder.addExtension(Extension.subjectKeyIdentifier, false,
                    new JcaX509ExtensionUtils().createSubjectKeyIdentifier(subjectPublicKeyInfo));

            // The attestation key signs TPM-generated data only
            // the LDevID key identifies the device as a client
            KeyPurposeId keyPurpose = attestationKey
                    ? KeyPurposeId.getInstance(IssuedCertificateAttributeHelper.TCG_KP_AIK_CERTIFICATE)
                    : KeyPurposeId.id_kp_clientAuth;
            x509v3CertificateBuilder.addExtension(Extension.extendedKeyUsage, true, new ExtendedKeyUsage(keyPurpose));
            x509v3CertificateBuilder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
            x509v3CertificateBuilder.addExtension(Extension.certificatePolicies, false, attestationKey
                    ? IssuedCertificateAttributeHelper.buildAttestationKeyPolicies()
                    : IssuedCertificateAttributeHelper.buildDeviceIdentityKeyPolicies());

            // Basic constraints
            x509v3CertificateBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));

            ContentSigner signer =
                    new JcaContentSignerBuilder(getSignatureAlgorithm()).setProvider("BC").build(privateKey);

            X509CertificateHolder holder = x509v3CertificateBuilder.build(signer);

            return new JcaX509CertificateConverter().setProvider("BC").getCertificate(holder);
        } catch (IOException | IllegalArgumentException | OperatorCreationException | CertificateException
                 | NoSuchAlgorithmException exception) {
            throw new CertificateProcessingException("Encountered error while generating "
                    + "identity credential: " + exception.getMessage(), exception);
        }
    }

    /**
     * Adapts native ML-DSA keys for BC signing, preserving already-compatible keys.
     * Native JKS loading is retained; BC provides the X.509 construction API
     * absent from the public JDK APIs.
     *
     * @param key configured ACA signing key
     * @return key compatible with the existing signing path
     */
    private static PrivateKey normalizeSigningKey(final PrivateKey key) {
        if (key instanceof MLDSAPrivateKey || !key.getAlgorithm().startsWith("ML-DSA")) {
            return key;
        }
        try {
            byte[] encoded = key.getEncoded();
            if (encoded == null) {
                throw new IllegalArgumentException("ML-DSA private key is not exportable");
            }
            return KeyFactory.getInstance("ML-DSA", "BC")
                    .generatePrivate(new PKCS8EncodedKeySpec(encoded));
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new CertificateProcessingException(
                    "Could not normalize the ML-DSA ACA private key", exception);
        }
    }

    /**
     * Returns a string representation of the signature algorithm that
     * will be used with the provided private key.
     *
     * @return signature algorithm associated with the private key
     */
    private String getSignatureAlgorithm() {
        if (privateKey instanceof RSAPrivateKey) {
            return "SHA256WithRSA";
        } else if (privateKey instanceof ECPrivateKey) {
            return "SHA256withECDSA";
        } else if (privateKey instanceof MLDSAPrivateKey mldsaKey) {
            return mldsaKey.getParameterSpec().getName();
        }
        throw new IllegalArgumentException(
                "Unsupported private key type: " + privateKey.getClass().getName());
    }
}
