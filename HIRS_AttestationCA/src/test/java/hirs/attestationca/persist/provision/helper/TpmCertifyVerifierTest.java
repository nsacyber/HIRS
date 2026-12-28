package hirs.attestationca.persist.provision.helper;

import com.google.protobuf.ByteString;
import hirs.attestationca.configuration.provisionerTpm2.ProvisionerTpm2;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.ASN1Sequence;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@link TpmCertifyVerifier} and {@link LdevidCertification}.
 */
public class TpmCertifyVerifierTest {

    private static final int RSA_KEY_BITS = 2048;

    private static final int RSA_KEY_BYTES = 256;

    private static final int P256_COORDINATE_BYTES = 32;

    private static final int TPM_ALG_RSA = 0x0001;

    private static final int TPM_ALG_ECC = 0x0023;

    private static final int TPM_ALG_SHA256 = 0x000B;

    private static final int TPM_ALG_NULL = 0x0010;

    private static final int TPM_ALG_RSASSA = 0x0014;

    private static final int TPM_ALG_ECDSA = 0x0018;

    private static final int TPM_ECC_NIST_P256 = 0x0003;

    private static final int SIGNING_KEY_ATTRIBUTES = 0x00040072;

    private static final int CLOCK_AND_FIRMWARE_BYTES = 25;

    private static final byte[] NONCE = {1, 2, 3, 4, 5, 6, 7, 8};

    private static final byte[] OTHER_NONCE = {9};

    private static final int NOT_TPM_GENERATED = 0x12345678;

    private static final short TPM_ST_ATTEST_QUOTE = (short) 0x8018;

    private static KeyPair rsaAk;

    private static KeyPair eccAk;

    private static KeyPair ldevid;

    private static ParsedTpmPublic rsaAkPub;

    private static ParsedTpmPublic eccAkPub;

    private static ParsedTpmPublic ldevidPub;

    /**
     * Creates an RSA AK, an ECC AK and an LDevID, with their TPM public areas.
     *
     * @throws Exception if a key cannot be created
     */
    @BeforeAll
    public static void keys() throws Exception {
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(RSA_KEY_BITS);
        rsaAk = rsa.generateKeyPair();
        ldevid = rsa.generateKeyPair();
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new ECGenParameterSpec("secp256r1"));
        eccAk = ec.generateKeyPair();
        rsaAkPub = TpmPublicHelper.parseTpmPublicArea(rsaPublicArea((RSAPublicKey) rsaAk.getPublic()));
        eccAkPub = TpmPublicHelper.parseTpmPublicArea(eccPublicArea((ECPublicKey) eccAk.getPublic()));
        ldevidPub = TpmPublicHelper.parseTpmPublicArea(rsaPublicArea((RSAPublicKey) ldevid.getPublic()));
    }

    /**
     * Tests that a certification of the LDevID, signed by an RSA or an ECC AK, verifies.
     *
     * @throws Exception if the attestation cannot be built
     */
    @Test
    public void validCertificationVerifies() throws Exception {
        byte[] attest = attest(TpmCertifyVerifier.TPM_GENERATED_VALUE, TpmCertifyVerifier.TPM_ST_ATTEST_CERTIFY,
                NONCE, TpmNameHelper.computeName(ldevidPub));

        assertEquals(Optional.empty(), TpmCertifyVerifier.verify(tpm2b(attest),
                rsaSignature(attest, rsaAk.getPrivate()), NONCE, ldevidPub, rsaAkPub));
        assertEquals(Optional.empty(), TpmCertifyVerifier.verify(tpm2b(attest),
                ecdsaSignature(attest, eccAk.getPrivate()), NONCE, ldevidPub, eccAkPub));
    }

    /**
     * Tests that multiple conditions fail:
     * another nonce,
     * another key's Name,
     * a signature by another key,
     * and data that cannot be read.
     *
     * @throws Exception if the attestation cannot be built
     */
    @Test
    public void invalidCertificationIsRefused() throws Exception {
        byte[] name = TpmNameHelper.computeName(ldevidPub);
        byte[] valid = attest(TpmCertifyVerifier.TPM_GENERATED_VALUE, TpmCertifyVerifier.TPM_ST_ATTEST_CERTIFY,
                NONCE, name);

        assertRefused("nonce", TpmCertifyVerifier.verify(tpm2b(valid), rsaSignature(valid, rsaAk.getPrivate()),
                OTHER_NONCE, ldevidPub, rsaAkPub));
        assertRefused("another key", TpmCertifyVerifier.verify(tpm2b(valid),
                rsaSignature(valid, rsaAk.getPrivate()), NONCE, rsaAkPub, rsaAkPub));
        assertRefused("does not verify", TpmCertifyVerifier.verify(tpm2b(valid),
                rsaSignature(valid, ldevid.getPrivate()), NONCE, ldevidPub, rsaAkPub));
        byte[] notGenerated = attest(NOT_TPM_GENERATED, TpmCertifyVerifier.TPM_ST_ATTEST_CERTIFY, NONCE, name);
        assertRefused("not generated by a TPM", TpmCertifyVerifier.verify(tpm2b(notGenerated),
                rsaSignature(notGenerated, rsaAk.getPrivate()), NONCE, ldevidPub, rsaAkPub));
        byte[] quote = attest(TpmCertifyVerifier.TPM_GENERATED_VALUE, TPM_ST_ATTEST_QUOTE, NONCE, name);
        assertRefused("not a TPM2_Certify", TpmCertifyVerifier.verify(tpm2b(quote),
                rsaSignature(quote, rsaAk.getPrivate()), NONCE, ldevidPub, rsaAkPub));
        assertRefused("could not be read", TpmCertifyVerifier.verify(new byte[] {0, 2, 1}, new byte[0], NONCE,
                ldevidPub, rsaAkPub));
    }

    /**
     * Tests that the ACA asks to certify the LDevID with the AK.
     *
     * @throws Exception if the attestation cannot be built
     */
    @Test
    public void ldevidCertificationRoundTrip() throws Exception {
        ProvisionerTpm2.IdentityClaim claim = ProvisionerTpm2.IdentityClaim.newBuilder()
                .setAkPublicArea(ByteString.copyFrom(rsaAkPub.publicArea()))
                .setLdevidPublicArea(ByteString.copyFrom(ldevidPub.publicArea()))
                .addKeyCandidates(candidate(1, rsaAkPub))
                .addKeyCandidates(candidate(2, ldevidPub))
                .buildPartial();

        ProvisionerTpm2.VerificationChallenge challenge = LdevidCertification.challenge(claim).orElseThrow();
        assertEquals(ByteString.copyFrom(new byte[] {2}), challenge.getKeyId());
        assertEquals(ByteString.copyFrom(new byte[] {1}), challenge.getCertify().getSigningKeyId());

        byte[] nonce = challenge.getCertify().getNonce().toByteArray();
        assertEquals(LdevidCertification.NONCE_LENGTH, nonce.length);
        assertFalse(Arrays.equals(nonce, LdevidCertification.challenge(claim).orElseThrow().getCertify().getNonce()
                .toByteArray()));
        byte[] attest = attest(TpmCertifyVerifier.TPM_GENERATED_VALUE, TpmCertifyVerifier.TPM_ST_ATTEST_CERTIFY,
                nonce, TpmNameHelper.computeName(ldevidPub));
        ProvisionerTpm2.CertificateRequest request = ProvisionerTpm2.CertificateRequest.newBuilder()
                .addVerificationResult(ProvisionerTpm2.VerificationResult.newBuilder()
                        .setKeyId(challenge.getKeyId())
                        .setCertify(ProvisionerTpm2.CertifyResult.newBuilder()
                                .setAttest(ByteString.copyFrom(tpm2b(attest)))
                                .setAttestSignature(ByteString.copyFrom(rsaSignature(attest, rsaAk.getPrivate())))))
                .buildPartial();

        assertEquals(Optional.empty(),
                LdevidCertification.verify(claim, request, nonce, rsaAkPub, ldevidPub));
        assertRefused("does not certify", LdevidCertification.verify(claim,
                ProvisionerTpm2.CertificateRequest.getDefaultInstance(), nonce, rsaAkPub, ldevidPub));
        assertRefused("nonce", LdevidCertification.verify(claim, request, OTHER_NONCE, rsaAkPub, ldevidPub));
        assertRefused("did not ask", LdevidCertification.verify(claim, request, null, rsaAkPub, ldevidPub));
        ProvisionerTpm2.IdentityClaim withoutCandidates = claim.toBuilder().clearKeyCandidates().buildPartial();
        assertTrue(LdevidCertification.challenge(withoutCandidates).isEmpty());
        assertRefused("key candidate", LdevidCertification.verify(withoutCandidates, request, nonce,
                rsaAkPub, ldevidPub));
    }

    private static ProvisionerTpm2.KeyCandidate candidate(final int keyId, final ParsedTpmPublic pub) {
        return ProvisionerTpm2.KeyCandidate.newBuilder()
                .setKeyId(ByteString.copyFrom(new byte[] {(byte) keyId}))
                .setTpm(ProvisionerTpm2.TpmKeyMaterial.newBuilder()
                        .setPublicArea(ByteString.copyFrom(pub.publicArea())))
                .buildPartial();
    }

    private static void assertRefused(final String expected, final Optional<String> refusal) {
        assertTrue(refusal.isPresent() && refusal.get().contains(expected), String.valueOf(refusal));
    }

    /**
     * Test TPMS_ATTEST of a certification.
     *
     * @param magic     the magic
     * @param type      the attestation type
     * @param extraData the qualifying data
     * @param name      the certified key's Name
     * @return the TPMS_ATTEST
     * @throws IOException never, writing to memory
     */
    private static byte[] attest(final int magic, final short type, final byte[] extraData, final byte[] name)
            throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(magic);
        out.writeShort(type);
        writeTpm2b(out, new byte[] {0, TPM_ALG_SHA256, 1});
        writeTpm2b(out, extraData);
        out.write(new byte[CLOCK_AND_FIRMWARE_BYTES]);
        writeTpm2b(out, name);
        writeTpm2b(out, new byte[] {0, TPM_ALG_SHA256, 2});
        return bytes.toByteArray();
    }

    private static byte[] rsaSignature(final byte[] attest, final PrivateKey key) throws Exception {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key);
        signer.update(attest);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(TPM_ALG_RSASSA);
        out.writeShort(TPM_ALG_SHA256);
        writeTpm2b(out, signer.sign());
        return bytes.toByteArray();
    }

    private static byte[] ecdsaSignature(final byte[] attest, final PrivateKey key) throws Exception {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(key);
        signer.update(attest);
        ASN1Sequence der = ASN1Sequence.getInstance(signer.sign());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(TPM_ALG_ECDSA);
        out.writeShort(TPM_ALG_SHA256);
        writeTpm2b(out, unsigned(ASN1Integer.getInstance(der.getObjectAt(0)).getValue(), P256_COORDINATE_BYTES));
        writeTpm2b(out, unsigned(ASN1Integer.getInstance(der.getObjectAt(1)).getValue(), P256_COORDINATE_BYTES));
        return bytes.toByteArray();
    }

    /**
     * A TPMT_PUBLIC for an RSA signing key with the RSASSA SHA-256 scheme.
     *
     * @param key the public key
     * @return the TPMT_PUBLIC
     * @throws IOException never, writing to memory
     */
    private static byte[] rsaPublicArea(final RSAPublicKey key) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(TPM_ALG_RSA);
        out.writeShort(TPM_ALG_SHA256);
        out.writeInt(SIGNING_KEY_ATTRIBUTES);
        writeTpm2b(out, new byte[0]);
        out.writeShort(TPM_ALG_NULL);
        out.writeShort(TPM_ALG_RSASSA);
        out.writeShort(TPM_ALG_SHA256);
        out.writeShort(RSA_KEY_BITS);
        out.writeInt(0);
        writeTpm2b(out, unsigned(key.getModulus(), RSA_KEY_BYTES));
        return bytes.toByteArray();
    }

    /**
     * A TPMT_PUBLIC for an ECC NIST P-256 signing key with the ECDSA SHA-256 scheme.
     *
     * @param key the public key
     * @return the TPMT_PUBLIC
     * @throws IOException never, writing to memory
     */
    private static byte[] eccPublicArea(final ECPublicKey key) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(TPM_ALG_ECC);
        out.writeShort(TPM_ALG_SHA256);
        out.writeInt(SIGNING_KEY_ATTRIBUTES);
        writeTpm2b(out, new byte[0]);
        out.writeShort(TPM_ALG_NULL);
        out.writeShort(TPM_ALG_ECDSA);
        out.writeShort(TPM_ALG_SHA256);
        out.writeShort(TPM_ECC_NIST_P256);
        out.writeShort(TPM_ALG_NULL);
        writeTpm2b(out, unsigned(key.getW().getAffineX(), P256_COORDINATE_BYTES));
        writeTpm2b(out, unsigned(key.getW().getAffineY(), P256_COORDINATE_BYTES));
        return bytes.toByteArray();
    }

    private static byte[] unsigned(final BigInteger value, final int length) {
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[length];
        int copy = Math.min(raw.length, length);
        System.arraycopy(raw, raw.length - copy, fixed, length - copy, copy);
        return fixed;
    }

    private static byte[] tpm2b(final byte[] value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        writeTpm2b(new DataOutputStream(bytes), value);
        return bytes.toByteArray();
    }

    private static void writeTpm2b(final DataOutputStream out, final byte[] value) throws IOException {
        out.writeShort(value.length);
        out.write(value);
    }
}
