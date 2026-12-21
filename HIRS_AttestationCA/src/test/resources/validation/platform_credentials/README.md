# Platform credential test patterns

Notes on the test patterns here that are invalid, re-encoded or generated.

| File | What it is |
|---|---|
| `Intel_pc1.cer` | **Invalid**: the subject alternative name is a bare `Name`, not `GeneralNames`. Kept as a negative test (`PlatformCredentialTest.rejectsPlatformCertificateWithMalformedSubjectAlternativeName`). |
| `TPM_INTC_Platform_Cert_RSA.txt` | **Invalid** Platform Certificate 1.1 (DER): `tcg-at-tcgCredentialSpecification` wraps its `TCGSpecificationVersion` in an extra SEQUENCE, `SEQUENCE { SEQUENCE { 1, 1, 9 } }`. Kept as a negative test (`PlatformCredentialTest.wrappedCredentialSpecificationIsReportedAsUndecodable`). |
| `TPM_INTC_Platform_Cert_RSA_reencoded.der` | Its correctly encoded copy, made by `PlatformCertificateTestPatternGenerationTest`. Everything else is unchanged; re-signed with `intel_chain/root/intermediate1.key`, so its signature does not verify against the issuer it names. |
| `nuc_plat_cert_1-1.pem` | Platform Certificate 1.1 base certificate bound to `certificates/nuc-2/tpmcert.pem`, issued by `intel_chain/root/intermediate1`, with no components and one platform property. Made by `PlatformCertificateTestPatternGenerationTest` from `nuc_plat_cert_1-1_policyreference.json`, `nuc_plat_cert_1-1_componentlist.json` and `nuc_plat_cert_1-1_extensions.json`. |
| `plat_cert2_certificate_label.pem` | `plat_cert2.pem` under a `CERTIFICATE` PEM label instead of `ATTRIBUTE CERTIFICATE`, for `CertificateTest.testImportPem`. |

To change a generated or re-encoded test pattern, see [`../generated/README.md`](../generated/README.md).
