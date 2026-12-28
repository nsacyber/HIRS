# Platform credential test patterns (2)

| File | What it is |
|---|---|
| `large_attribute_spec2.txt` | **Invalid** Platform Certificate 1.1 (DER): `tcg-at-tcgCredentialSpecification` wraps its `TCGSpecificationVersion` in an extra SEQUENCE, `SEQUENCE { SEQUENCE { 1, 1, 9 } }`. Kept as a negative test (`PlatformCredentialTest.wrappedCredentialSpecificationIsReportedAsUndecodable`). |
| `large_attribute_spec2_reencoded.der` | Its correctly encoded copy, made by `PlatformCertificateTestPatternGenerationTest`; carries `PlatformCredentialTest.testPlatformConfiguration5`. Everything else is unchanged; re-signed with `../platform_credentials/intel_chain/root/intermediate1.key`, so its signature does not verify against the issuer it names. |
