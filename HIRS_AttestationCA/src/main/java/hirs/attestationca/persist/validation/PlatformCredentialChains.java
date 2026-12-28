package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import lombok.extern.slf4j.Slf4j;
import paccor.cert.PlatformCertificate;
import paccor.cert.PlatformCertificateHolders;
import paccor.tcg.credential.CertificateIdentifierTrait;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Completes the chains of the platform certificates found for an EK.
 */
@Slf4j
public final class PlatformCredentialChains {

    private PlatformCredentialChains() {
    }

    /**
     * The certificates found with the rest of their chains.
     *
     * @param found        the certificates bound to the EK
     * @param samePlatform the stored certificates with the same platform serial number
     * @return the found certificates and the rest of their chains
     */
    public static List<PlatformCredential> complete(final Collection<PlatformCredential> found,
                                                    final Collection<PlatformCredential> samePlatform) {
        Map<Object, PlatformCredential> chain = new LinkedHashMap<>();
        found.forEach(certificate -> chain.putIfAbsent(key(certificate), certificate));
        boolean added = true;
        while (added) {
            added = false;
            for (PlatformCredential candidate : samePlatform) {
                if (!chain.containsKey(key(candidate)) && chain.values().stream()
                        .anyMatch(member -> buildsOn(member, candidate) || buildsOn(candidate, member))) {
                    chain.put(key(candidate), candidate);
                    added = true;
                }
            }
        }
        return List.copyOf(chain.values());
    }

    /**
     * What identifies a certificate in a chain: its database id, or the certificate itself before it is stored.
     *
     * @param certificate the certificate
     * @return the key
     */
    private static Object key(final PlatformCredential certificate) {
        return Optional.<Object>ofNullable(certificate.getId()).orElse(certificate);
    }

    /**
     * Whether a delta or rebase builds on another certificate.
     *
     * @param certificate the delta or rebase
     * @param anchor      the certificate it may build on
     * @return true if it builds on the anchor. Otherwise, false.
     */
    static boolean buildsOn(final PlatformCredential certificate, final PlatformCredential anchor) {
        if (PlatformCredential.CHAIN_TYPE_BASE.equals(certificate.getPlatformChainType())) {
            return false;
        }
        try {
            PlatformCertificate platformCertificate = certificate.getPlatformCertificate();
            PlatformCertificate anchorCertificate = anchor.getPlatformCertificate();
            List<CertificateIdentifierTrait> previous = platformCertificate.previousPlatformCertificateTraits();
            if (!previous.isEmpty()) {
                return previous.stream().anyMatch(trait -> anchorCertificate.identifies(trait.getTraitValue()));
            }
            return PlatformCertificateHolders.holderConsistent(platformCertificate, anchorCertificate);
        } catch (IOException e) {
            log.warn("Could not compare platform certificates {} and {}", certificate.getSerialNumber(),
                    anchor.getSerialNumber(), e);
            return false;
        }
    }
}
