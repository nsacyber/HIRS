package hirs.attestationca.persist.validation;

import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x509.Attribute;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.cert.X509AttributeCertificateHolder;
import org.bouncycastle.cert.X509v2AttributeCertificateBuilder;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import paccor.cli.ClientExitCodes;
import paccor.cli.RootCmd;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Makes the generated platform certificate test patterns.
 */
@EnabledIfEnvironmentVariable(named = "HIRS_UPDATE_TEST_PATTERNS", matches = "(?i)true")
public class PlatformCertificateTestPatternGenerationTest {

    private static final Path RESOURCES = Path.of("src", "test", "resources");

    private static final Path GENERATED = RESOURCES.resolve(Path.of("validation", "generated"));

    private static final Path PKI = GENERATED.resolve("pki");

    private static final Path PC20 = GENERATED.resolve("pc20");

    private static final Path PC11 = GENERATED.resolve("pc11");

    private static final Path PLATFORM_CREDENTIALS = RESOURCES.resolve(Path.of("validation", "platform_credentials"));

    private static final Path PLATFORM_CREDENTIALS_2 = RESOURCES.resolve(Path.of("validation",
            "platform_credentials_2"));

    private static final Path INTEL_CHAIN = PLATFORM_CREDENTIALS.resolve(Path.of("intel_chain", "root"));

    private static final Path NUC_EK = RESOURCES.resolve(Path.of("certificates", "nuc-2", "tpmcert.pem"));

    private static final Path OTHER_EK = RESOURCES.resolve(Path.of("certificates", "nuc-1", "tpmcert.pem"));

    private static final String[] VALID = {"--not-before", "20261201", "--not-after", "20461201"};

    /**
     * tcg-at-tcgCredentialSpecification.
     */
    private static final ASN1ObjectIdentifier CREDENTIAL_SPECIFICATION = new ASN1ObjectIdentifier("2.23.133.2.23");

    @TempDir
    private Path work;

    /**
     * Makes the Platform Certificate 2.0 and 1.1 test patterns.
     *
     * @throws IOException if a file cannot be read or written
     */
    @Test
    public void generateTestPatterns() throws IOException {
        String[] pc20 = inputs(PC20, "policyreference", "extensions");
        String[] pc11 = inputs(PC11, "policyreference", "extensions");
        String nucEk = NUC_EK.toString();
        String otherEk = OTHER_EK.toString();
        String platformKey = PC20.resolve("platform_key_spki.der").toString();

        // Platform Certificate 2.0: base (AC and PKC), a delta that replaces one memory module, and a rebase. The
        // PKC's subject key is a platform key; its cryptographic anchors reference the EK by issuer and serial number.
        Path pc20BaseAc = issue("pc20_base_ac.pem", "intermediate", join(VALID, pc20,
                "--serial", "2001", "--holder-cert", nucEk, "--components-json", json(PC20, "base")));
        Path pc20BasePkc = issue("pc20_base_pkc.pem", "intermediate", join(VALID,
                inputs(PC20, "base_pkc_policyreference", "extensions"),
                "--kind", "PKC", "--serial", "2002", "--subject-key", platformKey,
                "--subject-dn", "C=US,O=Intel Corporation,CN=DE3815TYKH GETY421001GV",
                "--components-json", json(PC20, "base")));
        Path pc20Delta = issue("pc20_delta.pem", "intermediate", join(VALID, pc20,
                "--serial", "2003", "--holder-cert", pc20BaseAc.toString(), "--prev-pcert", pc20BaseAc.toString(),
                "--components-json", json(PC20, "delta")));
        Path pc20Rebase = issue("pc20_rebase.pem", "intermediate", join(VALID, pc20,
                "--type", "rebase", "--serial", "2004", "--holder-cert", nucEk, "--prev-pcert", pc20Delta.toString(),
                "--components-json", json(PC20, "current")));

        // An attribute certificate whose holder is another EK and whose cryptographic anchors reference the NUC's EK
        // by the hash over its signature
        Path pc20BaseAcAnchored = issue("pc20_base_ac_anchored.pem", "intermediate", join(VALID,
                inputs(PC20, "base_ac_anchored_policyreference", "extensions"),
                "--serial", "2008", "--holder-cert", otherEk, "--components-json", json(PC20, "base")));

        // A public key certificate whose cryptographic anchors reference another EK
        Path pc20BasePkcOtherEk = issue("pc20_base_pkc_other_ek.pem", "intermediate", join(VALID,
                inputs(PC20, "base_pkc_other_ek_policyreference", "extensions"),
                "--kind", "PKC", "--serial", "2009", "--subject-key", platformKey,
                "--subject-dn", "C=US,O=Intel Corporation,CN=DE3815TYKH GETY421001GV",
                "--components-json", json(PC20, "base")));

        // A delta of pc20_base_ac.pem whose cryptographic anchors add another EK, as after a TPM replacement
        Path pc20DeltaAnchored = issue("pc20_delta_anchored.pem", "intermediate", join(VALID,
                inputs(PC20, "delta_anchored_policyreference", "extensions"),
                "--serial", "200A", "--holder-cert", pc20BaseAc.toString(), "--prev-pcert", pc20BaseAc.toString(),
                "--components-json", json(PC20, "delta")));

        // Platform Certificate 1.1: the delta's holder is the base (1.1 has no previous certificates attribute)
        Path pc11Base = issue("pc11_base.pem", "intermediate", join(VALID, pc11,
                "--serial", "1101", "--holder-cert", nucEk, "--components-json", json(PC11, "base")));
        Path pc11Delta = issue("pc11_delta.pem", "intermediate", join(VALID, pc11,
                "--serial", "1102", "--holder-cert", pc11Base.toString(), "--components-json", json(PC11, "delta")));

        // A Platform Certificate 1.1 whose holder is another EK and whose Targeting Information names the NUC's EK
        Path pc11BaseTargeted = issue("pc11_base_targeted.pem", "intermediate", join(VALID,
                inputs(PC11, "policyreference", "base_targeted_extensions"),
                "--serial", "1103", "--holder-cert", otherEk, "--components-json", json(PC11, "base")));

        // Negative test patterns
        Path unapplicableDelta = issue("neg_delta_unapplicable.pem", "intermediate", join(VALID, pc20,
                "--serial", "2005", "--holder-cert", nucEk, "--prev-pcert", pc20BaseAc.toString(),
                "--components-json", json(PC20, "delta_unapplicable")));
        Path impostorBase = issue("neg_chain_impostor_base.pem", "intermediate", join(VALID, pc20,
                "--serial", "2001", "--holder-cert", nucEk, "--components-json", json(PC20, "impostor_base")));
        Path untrustedIssuer = issue("neg_untrusted_issuer.pem", "untrusted", join(VALID, pc20,
                "--serial", "2006", "--holder-cert", nucEk, "--components-json", json(PC20, "base")));
        Path expired = issue("neg_expired.pem", "intermediate", join(new String[] {"--not-before", "20200101",
                "--not-after", "20210101"}, pc20,
                "--serial", "2007", "--holder-cert", nucEk, "--components-json", json(PC20, "base")));

        assertAll(Stream.of(pc20BaseAc, pc20BasePkc, pc20Delta, pc20Rebase, pc20BaseAcAnchored, pc20BasePkcOtherEk,
                        pc20DeltaAnchored, pc11Base, pc11Delta, pc11BaseTargeted, unapplicableDelta, impostorBase,
                        untrustedIssuer, expired)
                .map(generated -> () -> write(generated, GENERATED.resolve(generated.getFileName()))));
    }

    /**
     * Makes the Platform Certificate 1.1 base certificate bound to certificates/nuc-2/tpmcert.pem, issued by
     * validation/platform_credentials/intel_chain/root/intermediate1, which tests use as a valid certificate bound
     * to that EK.
     *
     * @throws IOException if a file cannot be read or written
     */
    @Test
    public void generateNucPlatformCertificate11() throws IOException {
        String name = "nuc_plat_cert_1-1";
        Path generated = issue(name + ".pem", INTEL_CHAIN.resolve("intermediate1.crt"),
                INTEL_CHAIN.resolve("intermediate1.key"), new String[] {
                        "--serial", "1001", "--not-before", "20260101", "--not-after", "20460101",
                        "--holder-cert", NUC_EK.toString(),
                        "--attributes-json", json(PLATFORM_CREDENTIALS, name + "_policyreference"),
                        "--components-json", json(PLATFORM_CREDENTIALS, name + "_componentlist"),
                        "--extensions-json", json(PLATFORM_CREDENTIALS, name + "_extensions"),
                        "--sig-profile", "rsa-sha256"});

        write(generated, PLATFORM_CREDENTIALS.resolve(name + ".pem"));
    }

    /**
     * Makes the correctly encoded copies of the two Platform Certificate 1.1 test patterns whose
     * tcg-at-tcgCredentialSpecification attribute wraps its TCGSpecificationVersion in an extra SEQUENCE.
     *
     * @throws Exception if a file cannot be read or written, or a copy cannot be signed
     */
    @Test
    public void generateReencodedCredentialSpecificationCopies() throws Exception {
        PrivateKey key = readKey(INTEL_CHAIN.resolve("intermediate1.key"));
        Path intel = work.resolve("TPM_INTC_Platform_Cert_RSA_reencoded.der");
        Files.write(intel, reencodeCredentialSpecification(
                PLATFORM_CREDENTIALS.resolve("TPM_INTC_Platform_Cert_RSA.txt"), key));
        Path large = work.resolve("large_attribute_spec2_reencoded.der");
        Files.write(large, reencodeCredentialSpecification(
                PLATFORM_CREDENTIALS_2.resolve("large_attribute_spec2.txt"), key));

        assertAll(() -> write(intel, PLATFORM_CREDENTIALS.resolve(intel.getFileName())),
                () -> write(large, PLATFORM_CREDENTIALS_2.resolve(large.getFileName())));
    }

    /**
     * Issues a platform certificate from the test PKI.
     *
     * @param name        the certificate's file name
     * @param ca          the issuing CA: intermediate or untrusted
     * @param certgenArgs the certgen arguments that describe the certificate
     * @return the certificate, as PEM
     */
    private Path issue(final String name, final String ca, final String[] certgenArgs) {
        return issue(name, PKI.resolve(ca + ".crt"), PKI.resolve(ca + ".key"), certgenArgs);
    }

    /**
     * Issues a platform certificate.
     *
     * @param name        the certificate's file name
     * @param caCert      the issuing CA's certificate
     * @param caKey       the issuing CA's private key
     * @param certgenArgs the certgen arguments that describe the certificate
     * @return the certificate, as PEM
     */
    private Path issue(final String name, final Path caCert, final Path caKey, final String[] certgenArgs) {
        Path envelope = work.resolve(name + ".json");
        Path certificate = work.resolve(name);
        paccor(join(new String[] {"certgen", "-q", "--issuer-cert", caCert.toString(), "--finalize",
                "--out", envelope.toString()}, certgenArgs));
        paccor("assemble", "-q", "--in", envelope.toString(), "--out", certificate.toString(), "--pem",
                "--local-key", caKey.toString(), "--issuer-cert", caCert.toString());
        return certificate;
    }

    /**
     * Runs a paccor command in this JVM, as the paccor CLI would.
     *
     * @param args the command and its arguments
     */
    private static void paccor(final String... args) {
        assertEquals(ClientExitCodes.SUCCESS.code(), RootCmd.commandLine().execute(args),
                () -> "paccor " + String.join(" ", args));
    }

    /**
     * Replaces a test pattern with the generated file.
     *
     * @param generated   the generated file
     * @param testPattern the test pattern in src/test/resources
     * @throws IOException if the file cannot be copied
     */
    private static void write(final Path generated, final Path testPattern) throws IOException {
        Files.copy(generated, testPattern, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * The attributes, extensions and hash algorithm arguments of a certificate.
     *
     * @param folder     the test pattern folder
     * @param attributes the attributes JSON in the folder, without .json
     * @param extensions the extensions JSON in the folder, without .json
     * @return the certgen arguments
     */
    private static String[] inputs(final Path folder, final String attributes, final String extensions) {
        return new String[] {"--attributes-json", json(folder, attributes),
                "--extensions-json", json(folder, extensions), "--hash-alg", "SHA-384"};
    }

    /**
     * The path of a JSON input.
     *
     * @param folder the folder holding it
     * @param name   its name without .json
     * @return the path
     */
    private static String json(final Path folder, final String name) {
        return folder.resolve(name + ".json").toString();
    }

    /**
     * Joins argument lists.
     *
     * @param first  the first arguments
     * @param second more arguments
     * @param rest   the last arguments
     * @return the arguments in order
     */
    private static String[] join(final String[] first, final String[] second, final String... rest) {
        List<String> args = new ArrayList<>(Arrays.asList(first));
        args.addAll(Arrays.asList(second));
        args.addAll(Arrays.asList(rest));
        return args.toArray(String[]::new);
    }

    /**
     * A copy of an attribute certificate.
     *
     * @param certificate the DER attribute certificate
     * @param key         the signing key
     * @return the DER copy
     * @throws IOException               if the certificate cannot be read
     * @throws OperatorCreationException if the signer cannot be made
     */
    private static byte[] reencodeCredentialSpecification(final Path certificate, final PrivateKey key)
            throws IOException, OperatorCreationException {
        X509AttributeCertificateHolder original = new X509AttributeCertificateHolder(Files.readAllBytes(certificate));
        X509v2AttributeCertificateBuilder builder = new X509v2AttributeCertificateBuilder(original.getHolder(),
                original.getIssuer(), original.getSerialNumber(), original.getNotBefore(), original.getNotAfter());
        for (Attribute attribute : original.getAttributes()) {
            ASN1Encodable[] values = attribute.getAttributeValues();
            if (attribute.getAttrType().equals(CREDENTIAL_SPECIFICATION)) {
                values = Arrays.stream(values).map(PlatformCertificateTestPatternGenerationTest::unwrap)
                        .toArray(ASN1Encodable[]::new);
            }
            builder.addAttribute(attribute.getAttrType(), values);
        }
        Extensions extensions = original.getExtensions();
        for (ASN1ObjectIdentifier oid : Optional.ofNullable(extensions).map(Extensions::getExtensionOIDs)
                .orElse(new ASN1ObjectIdentifier[0])) {
            builder.addExtension(extensions.getExtension(oid));
        }
        return builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(key)).getEncoded();
    }

    /**
     * The inner TCGSpecificationVersion of a value wrapped in one extra SEQUENCE.
     *
     * @param value the attribute value
     * @return the TCGSpecificationVersion
     */
    private static ASN1Encodable unwrap(final ASN1Encodable value) {
        ASN1Sequence sequence = ASN1Sequence.getInstance(value);
        return sequence.size() == 1 && sequence.getObjectAt(0) instanceof ASN1Sequence inner ? inner : value;
    }

    /**
     * Reads a PEM private key, PKCS#1 or PKCS#8.
     *
     * @param file the key file
     * @return the key
     * @throws IOException if the key cannot be read
     */
    private static PrivateKey readKey(final Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file); PEMParser parser = new PEMParser(reader)) {
            Object parsed = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter();
            return parsed instanceof PEMKeyPair pair
                    ? converter.getKeyPair(pair).getPrivate()
                    : converter.getPrivateKey(PrivateKeyInfo.getInstance(parsed));
        }
    }
}
