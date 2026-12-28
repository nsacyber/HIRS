package hirs.attestationca.persist.provision.helper;

import com.google.protobuf.ByteString;
import hirs.attestationca.configuration.provisionerTpm2.ProvisionerTpm2;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Optional;

/**
 * The proof that an LDevID key is resident in the device's TPM. The ACA asks the TPM to certify the LDevID
 * with the AK and checks the TPM2_Certify result in the certificate request.
 * The keys are named by the key_id of their KeyCandidate in the identity claim.
 */
public final class LdevidCertification {

    private static final byte[] NONCE_LABEL = "HIRS LDevID certification".getBytes(StandardCharsets.US_ASCII);

    private LdevidCertification() {
    }

    /**
     * The challenge to certify the claim's LDevID with its AK. The claim must offer both as key candidates.
     *
     * @param identityClaim   the identity claim
     * @param activationNonce the nonce sent with TPM2_MakeCredential for this provisioning session
     * @return the challenge, or empty if the claim has no LDevID or does not offer its keys as candidates
     */
    public static Optional<ProvisionerTpm2.VerificationChallenge> challenge(
            final ProvisionerTpm2.IdentityClaim identityClaim, final byte[] activationNonce) {
        if (!identityClaim.hasLdevidPublicArea()) {
            return Optional.empty();
        }
        Optional<ByteString> ldevidKeyId = keyId(identityClaim, identityClaim.getLdevidPublicArea());
        Optional<ByteString> akKeyId = keyId(identityClaim, identityClaim.getAkPublicArea());
        if (ldevidKeyId.isEmpty() || akKeyId.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(ProvisionerTpm2.VerificationChallenge.newBuilder()
                .setKeyId(ldevidKeyId.get())
                .setCertify(ProvisionerTpm2.CertifyChallenge.newBuilder()
                        .setNonce(ByteString.copyFrom(nonce(activationNonce)))
                        .setSigningKeyId(akKeyId.get()))
                .build());
    }

    /**
     * Checks that the certificate request proves the claim's LDevID is resident in the same TPM as its AK.
     *
     * @param identityClaim      the identity claim
     * @param certificateRequest the certificate request
     * @param activationNonce    the nonce sent with TPM2_MakeCredential for this provisioning session
     * @param akPub              the claim's AK public area
     * @param ldevidPub          the claim's LDevID public area
     * @return why the LDevID's residency is not proven, or empty if it is
     */
    public static Optional<String> verify(final ProvisionerTpm2.IdentityClaim identityClaim,
                                          final ProvisionerTpm2.CertificateRequest certificateRequest,
                                          final byte[] activationNonce, final ParsedTpmPublic akPub,
                                          final ParsedTpmPublic ldevidPub) {
        Optional<ByteString> ldevidKeyId = keyId(identityClaim, identityClaim.getLdevidPublicArea());
        if (ldevidKeyId.isEmpty()) {
            return Optional.of("The identity claim does not offer the LDevID as a key candidate, so it could not be "
                    + "certified.");
        }
        return certificateRequest.getVerificationResultList().stream()
                .filter(result -> result.getKeyId().equals(ldevidKeyId.get()) && result.hasCertify())
                .findFirst()
                .map(result -> TpmCertifyVerifier.verify(result.getCertify().getAttest().toByteArray(),
                        result.getCertify().getAttestSignature().toByteArray(), nonce(activationNonce), ldevidPub,
                        akPub))
                .orElse(Optional.of("The certificate request does not certify the LDevID with the AK."));
    }

    /**
     * The key_id of the claim's key candidate with this public area.
     *
     * @param identityClaim the identity claim
     * @param publicArea    the key's public area
     * @return the key_id, or empty if no key candidate has the public area
     */
    private static Optional<ByteString> keyId(final ProvisionerTpm2.IdentityClaim identityClaim,
                                              final ByteString publicArea) {
        return identityClaim.getKeyCandidatesList().stream()
                .filter(candidate -> candidate.hasTpm() && candidate.getTpm().getPublicArea().equals(publicArea))
                .map(ProvisionerTpm2.KeyCandidate::getKeyId)
                .findFirst();
    }

    /**
     * The qualifyingData of the certification, derived from the session's activation nonce so the ACA does not store
     * it: SHA-256 of a label and the nonce.
     *
     * @param activationNonce the nonce sent with TPM2_MakeCredential for this provisioning session
     * @return the certification nonce
     */
    static byte[] nonce(final byte[] activationNonce) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(NONCE_LABEL);
            digest.update(activationNonce);
            return digest.digest();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
