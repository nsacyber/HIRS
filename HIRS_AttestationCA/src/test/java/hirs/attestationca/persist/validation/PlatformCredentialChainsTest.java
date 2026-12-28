package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests completing the chains of the platform certificates found for an EK.
 */
public class PlatformCredentialChainsTest {

    private static final String GENERATED = "/validation/generated/";

    /**
     * Tests that a delta found through its cryptographic anchors brings in the base it builds on and the other delta
     * and rebase of that chain, and none of the platform's other certificates.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deltaBringsItsChain() throws Exception {
        PlatformCredential base = load("pc20_base_ac.pem");
        PlatformCredential delta = load("pc20_delta.pem");
        PlatformCredential rebase = load("pc20_rebase.pem");
        PlatformCredential anchoredDelta = load("pc20_delta_anchored.pem");
        List<PlatformCredential> samePlatform = List.of(base, delta, rebase, anchoredDelta,
                load("pc20_base_pkc.pem"), load("pc20_base_ac_anchored.pem"), load("pc11_base.pem"),
                load("pc11_delta.pem"));

        assertEquals(List.of(anchoredDelta, base, delta, rebase),
                PlatformCredentialChains.complete(List.of(anchoredDelta), samePlatform));
    }

    /**
     * Tests that a Platform Certificate 1.1 base brings in the delta whose holder names it, and a delta brings in its
     * base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11ChainIsLinkedThroughTheDeltaHolder() throws Exception {
        PlatformCredential base = load("pc11_base.pem");
        PlatformCredential delta = load("pc11_delta.pem");
        List<PlatformCredential> samePlatform = List.of(load("pc20_base_ac.pem"), base, delta);

        assertEquals(List.of(base, delta), PlatformCredentialChains.complete(List.of(base), samePlatform));
        assertEquals(List.of(delta, base), PlatformCredentialChains.complete(List.of(delta), samePlatform));
    }

    /**
     * Tests that a base without deltas stays alone.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void baseWithoutDeltasStaysAlone() throws Exception {
        PlatformCredential pkc = load("pc20_base_pkc.pem");

        assertEquals(List.of(pkc), PlatformCredentialChains.complete(List.of(pkc),
                List.of(pkc, load("pc20_base_ac_anchored.pem"), load("pc11_base.pem"))));
    }

    private PlatformCredential load(final String name) throws IOException, URISyntaxException {
        return new PlatformCredential(Path.of(Objects.requireNonNull(getClass().getResource(GENERATED + name), name)
                .toURI()));
    }
}
