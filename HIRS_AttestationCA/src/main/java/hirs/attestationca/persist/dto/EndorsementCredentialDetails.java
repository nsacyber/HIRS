package hirs.attestationca.persist.dto;

import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.DERNull;
import paccor.normalization.HexNormalizer;
import paccor.tcg.credential.CommonCriteriaMeasures;
import paccor.tcg.credential.TPMSecurityAssertions;
import paccor.tcg.credential.URIReference;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the certificate details page shows of an endorsement credential's TPM specification and TPM security assertions
 * (with their Common Criteria, FIPS and ISO 9000 assertions), read by paccor, under the names the page uses.
 */
public final class EndorsementCredentialDetails {

    private EndorsementCredentialDetails() {
    }

    /**
     * The page fields for the TPM specification and security assertions of a parsed endorsement credential. A field
     * the credential does not state is left out, and the page shows it as not present.
     *
     * @param credential the endorsement credential, parsed
     * @return the fields by page name
     */
    public static Map<String, String> fields(final EndorsementCredential credential) {
        Map<String, String> fields = new HashMap<>();
        Optional.ofNullable(credential.getTpmSpecification()).ifPresent(spec -> {
            fields.put("TPMSpecificationFamily", spec.getFamily().getString());
            fields.put("TPMSpecificationLevel", spec.getLevel().getValue().toString());
            fields.put("TPMSpecificationRevision", spec.getRevision().getValue().toString());
        });
        Optional.ofNullable(credential.getTpmSecurityAssertions()).ifPresent(assertions -> {
            securityAssertions(assertions, fields);
            Optional.ofNullable(assertions.getCcInfo()).ifPresent(measures -> commonCriteria(measures, fields));
            Optional.ofNullable(assertions.getFipsLevel()).map(PlatformCertificateDetails::fips).ifPresent(fips -> {
                put(fields, "FIPSLevelFipsVersion", fips.version());
                put(fields, "FIPSLevelSecurityLevel", upper(fips.level()));
                fields.put("FIPSLevelFipsPlus", String.valueOf(fips.plus()));
            });
            fields.put("iso9000Certified", String.valueOf(assertions.getIso9000Certified().isTrue()));
            Optional.ofNullable(assertions.getIso9000Uri()).ifPresent(uri -> fields.put("iso9000Uri", uri.getString()));
        });
        return fields;
    }

    private static void securityAssertions(final TPMSecurityAssertions assertions, final Map<String, String> fields) {
        // Version ::= INTEGER { v1(0) }: shown as the version it names
        fields.put("TPMSecurityAssertionsTpmSecAssertsVersion",
                assertions.getVersion().getValue().add(BigInteger.ONE).toString());
        fields.put("TPMSecurityAssertionsFieldUpgradeable",
                String.valueOf(assertions.getFieldUpgradable().isTrue()));
        put(fields, "TPMSecurityAssertionsEkGenType",
                constantName(PlatformCertificateDetails.enumText(assertions.getEkGenerationType())));
        put(fields, "TPMSecurityAssertionsEkGenerationLocation",
                constantName(PlatformCertificateDetails.enumText(assertions.getEkGenerationLocation())));
        put(fields, "TPMSecurityAssertionsEkCertificateGenerationLocation",
                constantName(PlatformCertificateDetails.enumText(assertions.getEkCertificateGenerationLocation())));
    }

    private static void commonCriteria(final CommonCriteriaMeasures measures, final Map<String, String> fields) {
        PlatformCertificateDetails.CommonCriteria cc = PlatformCertificateDetails.commonCriteria(measures);
        put(fields, "CommonCriteriaMeasuresCcVersion", cc.version());
        put(fields, "CommonCriteriaMeasuresAssuranceLevel", upper(cc.assuranceLevel()));
        put(fields, "CommonCriteriaMeasuresEvaluationStatus", upper(cc.evaluationStatus()));
        fields.put("CommonCriteriaMeasuresCcPlus", String.valueOf(cc.plus()));
        put(fields, "CommonCriteriaMeasuresStrengthOfFunction", upper(cc.strengthOfFunction()));
        put(fields, "CommonCriteriaMeasuresProfileOid", cc.profileOid());
        uri(measures.getProfileUri(), "CommonCriteriaMeasuresProfile", fields);
        put(fields, "CommonCriteriaMeasuresTargetOid", cc.targetOid());
        uri(measures.getTargetUri(), "CommonCriteriaMeasuresTarget", fields);
    }

    private static void uri(final URIReference reference, final String prefix, final Map<String, String> fields) {
        Optional.ofNullable(reference).ifPresent(uri -> {
            put(fields, prefix + "Uri", uri.getUniformResourceIdentifier().getString());
            Optional.ofNullable(uri.getHashAlgorithm()).ifPresent(algorithm -> {
                fields.put(prefix + "AlgOid", PlatformCertificateDetails.hashName(algorithm));
                Optional.ofNullable(algorithm.getParameters())
                        .filter(parameters -> !DERNull.INSTANCE.equals(parameters))
                        .ifPresent(parameters -> fields.put(prefix + "AlgParameters", hex(parameters)));
            });
        });
    }

    private static String hex(final ASN1Encodable value) {
        try {
            return HexNormalizer.toHexString(value.toASN1Primitive().getEncoded());
        } catch (IOException e) {
            throw new UncheckedIOException("Algorithm parameters could not be encoded", e);
        }
    }

    private static void put(final Map<String, String> fields, final String name, final String value) {
        Optional.ofNullable(value).ifPresent(text -> fields.put(name, text));
    }

    private static String upper(final String text) {
        return text == null ? null : text.toUpperCase(Locale.ROOT);
    }

    /**
     * An enumerated value as a constant name, such as TPM_MANUFACTURER for "tpm manufacturer".
     *
     * @param words the value as words, possibly null
     * @return the constant name, or null
     */
    private static String constantName(final String words) {
        return words == null ? null : words.toUpperCase(Locale.ROOT).replace(' ', '_');
    }
}
