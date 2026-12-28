package hirs.attestationca.persist.util;

import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.service.PlatformComponentResults;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests PCI ID translation for display with paccor's PCI IDs registry.
 */
public class AcaPciIdsTest {

    /**
     * Tests that a vendor and device ID pair is translated, and that other values pass through.
     */
    @Test
    public void translatesOnlyPciIds() {
        assertEquals("Intel Corporation", AcaPciIds.translateVendor("8086"));
        assertEquals("I210 Gigabit Network Connection", AcaPciIds.translateDevice("8086", "157B"));
        assertEquals("Intel(R) Corporation", AcaPciIds.translateVendor("Intel(R) Corporation"));
        assertEquals("157B", AcaPciIds.translateDevice("Intel Corporation", "157B"));
        assertEquals("80861", AcaPciIds.translateVendor("80861"), "only four-digit IDs are translated");
    }

    /**
     * Tests that the network controller of the generated NUC certificate gets its vendor and device names; the model
     * is translated with the vendor ID, before the manufacturer is replaced by the vendor name.
     *
     * @throws Exception if the test pattern cannot be read
     */
    @Test
    public void translatesComponentResults() throws Exception {
        PlatformCredential pc = new PlatformCredential(Path.of(Objects.requireNonNull(
                getClass().getResource("/validation/generated/pc20_base_ac.pem")).toURI()));
        List<ComponentResult> nic = AcaPciIds.translateResults(PlatformComponentResults.build(pc)).stream()
                .filter(component -> "00090002".equals(component.getComponentClassValue()))
                .toList();
        assertEquals(1, nic.size());
        assertEquals("Intel Corporation", nic.get(0).getManufacturer());
        assertEquals("I210 Gigabit Network Connection", nic.get(0).getModel());
    }
}
