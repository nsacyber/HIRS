package hirs.attestationca.persist.provision.helper;

import com.google.protobuf.ByteString;
import hirs.attestationca.configuration.provisionerTpm2.ProvisionerTpm2;

import java.util.Optional;

/**
 * The proof that an LDevID key is resident in the device's TPM. The ACA asks the TPM to certify the LDevID
 * with the AK and checks the TPM2_Certify result in the certificate request.
 * The keys are named by the key_id of their KeyCandidate in the identity claim.
 */
public final class LdevidCertification {

    /**
     * The length of the certification nonce.
     */
    public static final int NONCE_LENGTH = 32;

    private LdevidCertification() {
    }

    /**
     * The challenge to certify the claim's LDevID with its AK, with a new random nonce. The claim must offer both as
     * key candidates. The ACA keeps the challenge's nonce with the provisioning session to check the certification.
     *
     * @param identityClaim the identity claim
     * @return the challenge, or empty if the claim has no LDevID or does not offer its keys as candidates
     */
    public static Optional<ProvisionerTpm2.VerificationChallenge> challenge(
            final ProvisionerTpm2.IdentityClaim identityClaim) {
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
                        .setNonce(ByteString.copyFrom(ProvisionUtils.generateRandomBytes(NONCE_LENGTH)))
                        .setSigningKeyId(akKeyId.get()))
                .build());
    }

    /**
     * Checks that the certificate request proves the claim's LDevID is resident in the same TPM as its AK.
     *
     * @param identityClaim      the identity claim
     * @param certificateRequest the certificate request
     * @param certifyNonce       the nonce of the challenge sent for this provisioning session; null if none was sent
     * @param akPub              the claim's AK public area
     * @param ldevidPub          the claim's LDevID public area
     * @return why the LDevID's residency is not proven, or empty if it is
     */
    public static Optional<String> verify(final ProvisionerTpm2.IdentityClaim identityClaim,
                                          final ProvisionerTpm2.CertificateRequest certificateRequest,
                                          final byte[] certifyNonce, final ParsedTpmPublic akPub,
                                          final ParsedTpmPublic ldevidPub) {
        if (certifyNonce == null) {
            return Optional.of("The ACA did not ask to certify the LDevID in this provisioning session.");
        }
        Optional<ByteString> ldevidKeyId = keyId(identityClaim, identityClaim.getLdevidPublicArea());
        if (ldevidKeyId.isEmpty()) {
            return Optional.of("The identity claim does not offer the LDevID as a key candidate, so it could not be "
                    + "certified.");
        }
        return certificateRequest.getVerificationResultList().stream()
                .filter(result -> result.getKeyId().equals(ldevidKeyId.get()) && result.hasCertify())
                .findFirst()
                .map(result -> TpmCertifyVerifier.verify(result.getCertify().getAttest().toByteArray(),
                        result.getCertify().getAttestSignature().toByteArray(), certifyNonce, ldevidPub,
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
}
