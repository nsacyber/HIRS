package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.userdefined.info.ComponentInfo;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests reading a provisioner's hardware manifest (paccorOutput) into ComponentInfo objects through paccor.
 */
public class PaccorOutputParsingTest {

    /**
     * A component given only as traits (the Platform Certificate 2.0 form), and one in the flat form.
     */
    private static final String MANIFEST = """
            {
              "PLATFORM": {},
              "COMPONENTS": [
                {
                  "TRAITS": [
                    {"TRAITREGISTRY": "2.23.133.18.3.5", "COMPONENTCLASS": "02010400"},
                    {"traitCategory": "2.23.133.19.2.8", "traitRegistry": "2.23.133.18.3.5",
                     "utf8": "1C5C:1C5C:ACE42E"},
                    {"traitCategory": "2.23.133.19.2.9", "traitRegistry": "2.23.133.18.3.5", "utf8": "HFM512GD3JX013N"},
                    {"traitCategory": "2.23.133.19.2.10", "traitRegistry": "2.23.133.18.3.5", "utf8": "ABC8X873"}
                  ]
                },
                {
                  "COMPONENTCLASS": {"COMPONENTCLASSREGISTRY": "2.23.133.18.3.1", "COMPONENTCLASSVALUE": "00060001"},
                  "MANUFACTURER": "Kingston",
                  "MODEL": "9905428-155.A00LF",
                  "SERIAL": "1F2E3D4C"
                }
              ]
            }
            """;

    /**
     * Tests that trait-only and flat components are both read, with their class and registry.
     *
     * @throws IOException if the manifest cannot be read
     */
    @Test
    public void readsTraitAndFlatComponents() throws IOException {
        List<ComponentInfo> components = SupplyChainCredentialValidator.getComponentInfoFromPaccorOutput(
                "host", MANIFEST);

        assertEquals(2, components.size());
        ComponentInfo drive = components.get(0);
        assertEquals("1C5C:1C5C:ACE42E", drive.getComponentManufacturer());
        assertEquals("HFM512GD3JX013N", drive.getComponentModel());
        assertEquals("ABC8X873", drive.getComponentSerial());
        assertEquals("Not Specified", drive.getComponentRevision());
        assertEquals("02010400", drive.getComponentClassValue());
        assertEquals("2.23.133.18.3.5", drive.getComponentClassRegistry());
        ComponentInfo memory = components.get(1);
        assertEquals("Kingston", memory.getComponentManufacturer());
        assertEquals("1F2E3D4C", memory.getComponentSerial());
        assertEquals("00060001", memory.getComponentClassValue());
        assertEquals("2.23.133.18.3.1", memory.getComponentClassRegistry());
    }

    /**
     * Tests that a manifest that is not JSON is reported as an IOException, which callers handle.
     */
    @Test
    public void unreadableManifestIsAnIoException() {
        assertThrows(IOException.class,
                () -> SupplyChainCredentialValidator.getComponentInfoFromPaccorOutput("host", "{ not json"));
    }
}
