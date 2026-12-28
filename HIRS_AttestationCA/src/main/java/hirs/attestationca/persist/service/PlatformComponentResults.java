package hirs.attestationca.persist.service;

import hirs.attestationca.persist.entity.manager.ComponentResultRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import paccor.tcg.credential.TraitMap;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds and saves the ComponentResult rows for a platform certificate's components, from the canonical traits paccor
 * reads for every platform configuration version (1, 2 and 3).
 */
public final class PlatformComponentResults {

    private PlatformComponentResults() {
    }

    /**
     * The component results of a platform certificate, in certificate order. Each is marked not failed, and delta when
     * the certificate is not a base or rebase.
     *
     * @param platformCredential the platform certificate
     * @return the component results; empty if the certificate has no components
     * @throws IOException if the certificate cannot be read
     */
    public static List<ComponentResult> build(final PlatformCredential platformCredential) throws IOException {
        int configVersion = platformCredential.getPlatformConfigurationVersion();
        List<ComponentResult> results = new ArrayList<>();
        for (TraitMap component : platformCredential.getPlatformComponents()) {
            ComponentResult result = new ComponentResult(platformCredential.getPlatformSerial(),
                    platformCredential.getSerialNumber().toString(), platformCredential.getPlatformChainType(),
                    component, configVersion);
            result.setFailedValidation(false);
            result.setDelta(!platformCredential.isPlatformBase());
            results.add(result);
        }
        return results;
    }

    /**
     * Builds the component results of a platform certificate and saves them.
     *
     * @param platformCredential        the platform certificate
     * @param componentResultRepository where to save them
     * @throws IOException if the certificate cannot be read
     */
    public static void save(final PlatformCredential platformCredential,
                            final ComponentResultRepository componentResultRepository) throws IOException {
        for (ComponentResult result : build(platformCredential)) {
            componentResultRepository.save(result);
        }
    }
}
