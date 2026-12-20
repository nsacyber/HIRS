package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.info.ComponentInfo;
import hirs.attestationca.persist.exceptions.SupplyChainValidatorException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.CertException;
import org.bouncycastle.cert.X509AttributeCertificateHolder;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentVerifierProvider;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.util.encoders.Hex;
import paccor.crypto.IssuerCertificateChecker;
import paccor.crypto.TrustPathResult;
import paccor.json.HardwareManifestJsonHelper;
import paccor.normalization.PlatformConfigurationNormalizer;
import paccor.tcg.credential.ComponentClassTrait;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.TraitCollection;
import paccor.tcg.credential.TraitMap;

import javax.security.auth.x500.X500Principal;
import java.io.IOException;
import java.security.InvalidKeyException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PublicKey;
import java.security.Security;
import java.security.SignatureException;
import java.security.cert.Certificate;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Base class used for supply chain credential validators. This class provides common functionality and
 * structure for validators
 */
@Slf4j
public class SupplyChainCredentialValidator {

    /**
     * Used to identify and clear a nuc.
     */
    public static final int NUC_VARIABLE_BIT = 159;

    /**
     * AppraisalStatus message for a valid endorsement certificate appraisal.
     */
    public static final String ENDORSEMENT_VALID = "Endorsement Certificate Successfully Validated";

    /**
     * AppraisalStatus message for a valid platform certificate appraisal.
     */
    public static final String PLATFORM_VALID = "Platform Certificate Successfully Validated";

    /**
     * AppraisalStatus message for a valid platform certificate attributes appraisal.
     */
    public static final String PLATFORM_ATTRIBUTES_VALID =
            "Platform Certificate Attributes Successfully Validated";

    /**
     * AppraisalStatus message for a valid firmware appraisal.
     */
    public static final String FIRMWARE_VALID = "Firmware Successfully Validated";

    /*
     * Ensure that BouncyCastle is configured as a javax.security.Security provider, as this
     * class expects it to be available.
     */
    static {
        Security.addProvider(new BouncyCastleProvider());
    }

    /**
     * Protected constructor was created to silence checkstyle.
     */
    protected SupplyChainCredentialValidator() {
    }

    /**
     * Checks that a certificate chains, through certificates in the trust store, to a self-signed trust anchor in it.
     * Validity windows of the path's certificates are checked only when enforceValidity is set.
     *
     * @param cert            certificate to validate
     * @param trustStore      trust store holding trusted root and intermediate certificates
     * @param enforceValidity whether every certificate of the path must be within its validity window now
     * @return validation result with the reasons when it fails
     * @throws SupplyChainValidatorException if the certificate or trust store is missing or cannot be read
     */
    public static TrustPathResult checkCertificatePath(final X509Certificate cert, final KeyStore trustStore,
                                                       final boolean enforceValidity)
            throws SupplyChainValidatorException {
        if (cert == null || trustStore == null) {
            throw new SupplyChainValidatorException("Certificate or trust store is null");
        }
        try {
            List<X509CertificateHolder> certificates = trustStoreCertificates(trustStore);
            if (certificates.isEmpty()) {
                throw new SupplyChainValidatorException("Truststore is empty");
            }
            return new IssuerCertificateChecker(Clock.systemUTC(), enforceValidity)
                    .validateCertificate(new JcaX509CertificateHolder(cert), certificates);
        } catch (CertificateEncodingException e) {
            throw new SupplyChainValidatorException("The certificate could not be encoded", e);
        }
    }

    /**
     * Checks that a certificate chains to a trust anchor in the trust store, without enforcing validity windows.
     *
     * @param cert       certificate to validate
     * @param trustStore trust store holding trusted root and intermediate certificates
     * @return true if the certificate chains to a trust anchor
     * @throws SupplyChainValidatorException if the certificate or trust store is missing or cannot be read
     */
    public static boolean verifyCertificate(final X509Certificate cert,
                                            final KeyStore trustStore) throws SupplyChainValidatorException {
        return checkCertificatePath(cert, trustStore, false).ok();
    }

    /**
     * The certificates in a trust store.
     *
     * @param trustStore the trust store
     * @return its certificates
     * @throws SupplyChainValidatorException if the trust store cannot be read
     */
    public static List<X509CertificateHolder> trustStoreCertificates(final KeyStore trustStore)
            throws SupplyChainValidatorException {
        try {
            List<X509CertificateHolder> certificates = new ArrayList<>();
            for (String alias : Collections.list(trustStore.aliases())) {
                Certificate certificate = trustStore.getCertificate(alias);
                if (certificate != null) {
                    certificates.add(new X509CertificateHolder(certificate.getEncoded()));
                }
            }
            return certificates;
        } catch (KeyStoreException | CertificateEncodingException | IOException e) {
            throw new SupplyChainValidatorException("Error reading the trust store", e);
        }
    }

    /**
     * Parses the hardware manifest a provisioner reports into ComponentInfo objects,
     * through paccor's {@link HardwareManifestJsonHelper}.
     *
     * @param hostName     the host machine associated with the component
     * @param paccorOutput the hardware manifest
     * @return a list of ComponentInfo objects built from paccorOutput
     * @throws java.io.IOException if the manifest cannot be read
     */
    public static List<ComponentInfo> getComponentInfoFromPaccorOutput(final String hostName,
                                                                       final String paccorOutput)
            throws IOException {
        List<ComponentInfo> componentInfoList = new ArrayList<>();

        if (StringUtils.isNotEmpty(paccorOutput)) {
            HardwareManifestJsonHelper manifest;
            try {
                manifest = HardwareManifestJsonHelper.fromJson(paccorOutput);
            } catch (RuntimeException e) {
                throw new IOException("The hardware manifest could not be read: " + e.getMessage(), e);
            }
            if (manifest == null) {
                throw new IOException("The hardware manifest could not be read");
            }
            for (TraitMap component : manifestComponents(manifest)) {
                componentInfoList.add(componentInfo(hostName, TraitCollection.from(component)));
            }
        }

        return componentInfoList;
    }

    /**
     * The manifest's components as canonical traits, from whichever platform configuration form it uses.
     *
     * @param manifest the hardware manifest
     * @return its components; empty if it states none
     */
    static List<TraitMap> manifestComponents(final HardwareManifestJsonHelper manifest) {
        if (manifest.pcV3() != null) {
            return PlatformConfigurationNormalizer.componentsForValidation(manifest.pcV3());
        }
        if (manifest.pcV2() != null) {
            return PlatformConfigurationNormalizer.componentsForValidation(manifest.pcV2());
        }
        if (manifest.pcV1() != null) {
            return PlatformConfigurationNormalizer.componentsForValidation(manifest.pcV1());
        }
        return List.of();
    }

    private static ComponentInfo componentInfo(final String hostName, final TraitCollection traits) {
        String manufacturer = traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentManufacturer)
                .orElse(StringUtils.EMPTY);
        String model = traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentModel)
                .orElse(StringUtils.EMPTY);
        String serial = traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentSerial)
                .orElse(StringUtils.EMPTY);
        String revision = traits.firstStringWithCategory(TCGObjectIdentifier.tcgTrCatComponentRevision)
                .orElse(StringUtils.EMPTY);
        return traits.stream()
                .filter(ComponentClassTrait.class::isInstance)
                .map(ComponentClassTrait.class::cast)
                .findFirst()
                .map(componentClass -> new ComponentInfo(hostName, manufacturer, model, serial, revision,
                        Hex.toHexString(componentClass.getTraitValue().getOctets()).toUpperCase(Locale.ROOT),
                        componentClass.getTraitRegistry().getId()))
                .orElseGet(() -> new ComponentInfo(hostName, manufacturer, model, serial, revision));
    }

    /**
     * Checks if the issuer info of an attribute cert matches the supposed signing cert's
     * distinguished name.
     *
     * @param cert        the attribute certificate with the signature to validate
     * @param signingCert the certificate with the public key to validate
     * @return boolean indicating if the names
     * @throws SupplyChainValidatorException tried to validate using null certificates
     */
    public static boolean issuerMatchesSubjectDN(final X509AttributeCertificateHolder cert,
                                                 final X509Certificate signingCert)
            throws SupplyChainValidatorException {
        if (cert == null || signingCert == null) {
            throw new SupplyChainValidatorException("Certificate or signing certificate is null");
        }
        String signingCertSubjectDN = signingCert.getSubjectX500Principal().getName();
        X500Name namedSubjectDN = new X500Name(signingCertSubjectDN);

        X500Name issuerDN = cert.getIssuer().getNames()[0];

        // equality check ignore DN component ordering
        return issuerDN.equals(namedSubjectDN);
    }

    /**
     * Checks if the issuer info of a public-key cert matches the supposed signing cert's
     * distinguished name.
     *
     * @param cert        the public-key certificate with the signature to validate
     * @param signingCert the certificate with the public key to validate
     * @return boolean indicating if the names
     * @throws SupplyChainValidatorException tried to validate using null certificates
     */
    public static boolean issuerMatchesSubjectDN(final X509Certificate cert,
                                                 final X509Certificate signingCert)
            throws SupplyChainValidatorException {
        if (cert == null || signingCert == null) {
            throw new SupplyChainValidatorException("Certificate or signing certificate is null");
        }
        String signingCertSubjectDN = signingCert.getSubjectX500Principal().
                getName(X500Principal.RFC1779);
        X500Name namedSubjectDN = new X500Name(signingCertSubjectDN);

        String certIssuerDN = cert.getIssuerX500Principal().getName();
        X500Name namedIssuerDN = new X500Name(certIssuerDN);

        // equality check ignore DN component ordering
        return namedIssuerDN.equals(namedSubjectDN);
    }

    /**
     * Checks if the signature of an attribute cert is validated against the signing cert's public
     * key.
     *
     * @param cert        the public-key certificate with the signature to validate
     * @param signingCert the certificate with the public key to validate
     * @return boolean indicating if the validation passed
     * @throws SupplyChainValidatorException tried to validate using null certificates
     */
    public static boolean signatureMatchesPublicKey(final X509Certificate cert,
                                                    final X509Certificate signingCert)
            throws SupplyChainValidatorException {
        if (cert == null || signingCert == null) {
            throw new SupplyChainValidatorException("Certificate or signing certificate is null");
        }
        try {
            cert.verify(signingCert.getPublicKey(), BouncyCastleProvider.PROVIDER_NAME);
            return true;
        } catch (InvalidKeyException e) {
            log.info("Incorrect key given to validate this cert's signature");
        } catch (CertificateException e) {
            log.info("Encoding error while validating this cert's signature");
        } catch (NoSuchAlgorithmException e) {
            log.info("Unsupported signature algorithm found during validation");
        } catch (NoSuchProviderException e) {
            log.info("Incorrect provider for cert signature validation");
        } catch (SignatureException e) {
            log.info("{}.verify({})", cert.getSubjectX500Principal(), signingCert.getSubjectX500Principal());
        }
        return false;

    }

    /**
     * Checks if the signature of a public-key cert is validated against the signing cert's public
     * key.
     *
     * @param cert        the attribute certificate with the signature to validate
     * @param signingCert the certificate with the public key to validate
     * @return boolean indicating if the validation passed
     * @throws SupplyChainValidatorException tried to validate using null certificates
     */
    public static boolean signatureMatchesPublicKey(final X509AttributeCertificateHolder cert,
                                                    final X509Certificate signingCert)
            throws SupplyChainValidatorException {
        if (signingCert == null) {
            throw new SupplyChainValidatorException("Signing certificate is null");
        }
        return signatureMatchesPublicKey(cert, signingCert.getPublicKey());
    }

    /**
     * Checks if an X509 Attribute Certificate is valid directly against a public key.
     *
     * @param cert       the attribute certificate with the signature to validate
     * @param signingKey the key to use to check the attribute cert
     * @return boolean indicating if the validation passed
     * @throws SupplyChainValidatorException tried to validate using null certificates
     */
    public static boolean signatureMatchesPublicKey(final X509AttributeCertificateHolder cert,
                                                    final PublicKey signingKey)
            throws SupplyChainValidatorException {
        if (cert == null || signingKey == null) {
            throw new SupplyChainValidatorException("Certificate or signing certificate is null");
        }
        ContentVerifierProvider contentVerifierProvider;
        try {
            contentVerifierProvider =
                    new JcaContentVerifierProviderBuilder().setProvider("BC").build(signingKey);
            return cert.isSignatureValid(contentVerifierProvider);
        } catch (OperatorCreationException | CertException e) {
            log.info("Exception thrown while verifying certificate", e);
            log.info("{}.isSignatureValid({})", cert.getSerialNumber(), signingKey.getFormat());
            return false;
        }
    }

    /**
     * Checks whether given X.509 public-key certificate is self-signed. If the cert can be
     * verified using its own public key, that means it was self-signed.
     *
     * @param cert X.509 Certificate
     * @return boolean indicating if the cert was self-signed
     */
    private static boolean isSelfSigned(final X509Certificate cert)
            throws SupplyChainValidatorException {
        if (cert == null) {
            throw new SupplyChainValidatorException("Certificate is null");
        }
        try {
            PublicKey key = cert.getPublicKey();
            cert.verify(key);
            return true;
        } catch (SignatureException | InvalidKeyException ex) {
            return false;
        } catch (CertificateException | NoSuchAlgorithmException | NoSuchProviderException ex) {
            log.error("Exception occurred while checking if cert is self-signed", ex);
            return false;
        }
    }
}
