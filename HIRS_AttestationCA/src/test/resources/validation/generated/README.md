# Generated platform certificate test patterns

`PlatformCertificateTestPatternGenerationTest` makes these certificates from their inputs with paccor's certgen and
assemble commands. It runs only when `HIRS_UPDATE_TEST_PATTERNS=true`. You don't need to edit the certificates
by hand. After changing an input, run the generator, review the diff, and commit the inputs and certificates together.
Rerunning with unchanged inputs and the same paccor release rewrites identical files.

```bash
HIRS_UPDATE_TEST_PATTERNS=true ./gradlew :HIRS_AttestationCA:test \
    --tests '*PlatformCertificateTestPatternGenerationTest' --rerun
```

`--rerun` is needed because the environment variable is not an input of the test task: without it, Gradle may reuse
the result of a build in which the generator was skipped.

`GeneratedPlatformCertificateTestPatternsTest` checks each certificate with the ACA's platform credential validation,
`CredentialValidator.validatePlatformCredential`. Aspects checked include the signature, trust path to the root,
validity and profile.
`PlatformAttributeValidatorTest` checks their components and chains with
`CredentialValidator.validatePlatformCredentialAttributes`.

All certificates describe one Intel NUC (DE3815TYKH, platform serial `GETY421001GV`) whose TPM's EK is
`certificates/nuc-2/tpmcert.pem`. Serial numbers are given to paccor in hexadecimal (`--serial 2001` is 0x2001).

## Inputs (`pc20/`, `pc11/`)

Each folder holds the paccor inputs of one Platform Certificate version: `policyreference.json` (attributes),
`extensions.json`, and component lists in paccor's component JSON. `base.json` and `current.json` are also the
manifests a provisioner reports (`paccorOutput`) for the platform before and after the memory module was replaced;
the PC 2.0 manifests carry traits, the PC 1.1 manifests do not.

| File | Used for |
|---|---|
| `base.json` | The base certificates, and the platform as shipped |
| `delta.json` | The delta: one memory module removed, another added |
| `current.json` | The rebase, and the platform after the delta |
| `pc20/delta_unapplicable.json` | `neg_delta_unapplicable.pem` |
| `pc20/impostor_base.json` | `neg_chain_impostor_base.pem` |
| `pc20/base_pkc_policyreference.json` | The attributes of `pc20_base_pkc.pem`: a cryptographicAnchors trait (category tcg-tr-cat-EKCertificate) naming the NUC's EK by issuer and serial number |
| `pc20/base_ac_anchored_policyreference.json` | The attributes of `pc20_base_ac_anchored.pem`: a cryptographicAnchors trait naming the NUC's EK by the SHA-384 hash over its signature |
| `pc20/base_pkc_other_ek_policyreference.json` | The attributes of `pc20_base_pkc_other_ek.pem`: a cryptographicAnchors trait naming `certificates/nuc-1/tpmcert.pem` |
| `pc20/delta_anchored_policyreference.json` | The attributes of `pc20_delta_anchored.pem`: the same trait, naming `certificates/nuc-1/tpmcert.pem` |
| `pc20/platform_key_spki.der` | The subject public key of the PKCs: a test-only RSA 2048 platform key, whose private key was not kept |
| `pc11/base_targeted_extensions.json` | The extensions of `pc11_base_targeted.pem`: a Targeting Information target for the NUC's EK. Its `FILE` path is relative to `HIRS_AttestationCA`, where the test runs |

## Test PKI (`pki/`)

| File | What it is |
|---|---|
| `root.crt`, `root.key` | HIRS Test Root CA (RSA 3072, SHA-384). The trust anchor. |
| `intermediate.crt`, `intermediate.key` | HIRS Test Platform Certificate Issuer, signed by the root. Issues every certificate except `neg_untrusted_issuer.pem`. |
| `untrusted.crt`, `untrusted.key` | HIRS Test Untrusted CA, self-signed and outside the trust anchors. |

Test-only keys, made once with OpenSSL. New keys would change every certificate.

## Certificates

Every positive passes both the credential checks and the component checks against the manifest and previous certificates listed.

| File | Kind | Validate with | Expected |
|---|---|---|---|
| `pc20_base_ac.pem` | PC 2.0 base, attribute certificate; holder is the EK | `pc20/base.json` | pass |
| `pc20_base_pkc.pem` | PC 2.0 base, public key certificate with a platform subject key; its cryptographic anchors name the EK by issuer and serial number | `pc20/base.json` | pass |
| `pc20_base_ac_anchored.pem` | PC 2.0 base, attribute certificate whose holder is `certificates/nuc-1/tpmcert.pem` and whose cryptographic anchors name the NUC's EK by hash | `pc20/base.json` | pass |
| `pc20_base_pkc_other_ek.pem` | PC 2.0 base, public key certificate whose cryptographic anchors name `certificates/nuc-1/tpmcert.pem` | `pc20/base.json` | pass; not bound to the NUC's EK in HIRS |
| `pc20_delta.pem` | PC 2.0 delta: one memory module replaced. Holder is the EK; `PreviousPlatformCertificates` names the base | `pc20/current.json`, previous `pc20_base_ac.pem` | pass |
| `pc20_rebase.pem` | PC 2.0 rebase of the platform after the delta. `PreviousPlatformCertificates` names the base and the delta | `pc20/current.json`, previous `pc20_base_ac.pem` and `pc20_delta.pem` | pass; fails with only the delta, which then builds on nothing in the chain |
| `pc20_delta_anchored.pem` | PC 2.0 delta of `pc20_base_ac.pem` whose cryptographic anchors add `certificates/nuc-1/tpmcert.pem`, as after a TPM replacement | `pc20/current.json`, previous `pc20_base_ac.pem` | pass |
| `pc11_base.pem` | PC 1.1 base, attribute certificate | `pc11/base.json` | pass |
| `pc11_delta.pem` | PC 1.1 delta; its holder is the base (PC 1.1 has no previous certificates attribute) | `pc11/current.json`, previous `pc11_base.pem` | pass |
| `pc11_base_targeted.pem` | PC 1.1 base whose holder is `certificates/nuc-1/tpmcert.pem` and whose Targeting Information names the NUC's EK | `pc11/base.json` | pass |
| `neg_delta_unapplicable.pem` | PC 2.0 delta that removes a component the base does not have | `pc20/current.json`, previous `pc20_base_ac.pem` | fail: delta components could not be applied |
| `neg_chain_impostor_base.pem` | A "base" with `pc20_base_ac.pem`'s issuer and serial number but different components | `pc20_delta.pem` with this as its previous certificate | fail: the delta does not build on it (the hashed identifier does not match) |
| `neg_untrusted_issuer.pem` | PC 2.0 base issued by the untrusted CA | a trust store of `root.crt` and `intermediate.crt` | fail: the signature does not verify with any certificate of the trust store |
| `neg_expired.pem` | PC 2.0 base valid 2020-01-01 to 2021-01-01 | `pc20/base.json` | fail: platform certificate EXPIRED, unless expired certificates are accepted |

`pc20_base_ac.pem` validated against `pc20/current.json` also fails (a component changed). A malformed TCG credential
specification attribute is covered by the test patterns in `../platform_credentials/` and `../platform_credentials_2/`.
