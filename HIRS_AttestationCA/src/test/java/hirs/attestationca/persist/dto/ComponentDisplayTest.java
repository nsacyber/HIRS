package hirs.attestationca.persist.dto;

import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.service.PlatformComponentResults;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.junit.jupiter.api.Test;
import paccor.normalization.decode.ComponentDecoder;
import paccor.normalization.decode.ComponentFields;
import paccor.normalization.registry.Registries;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests what the certificate details page shows of platform certificate components.
 */
public class ComponentDisplayTest {

    private static final ComponentDecoder DECODER = new ComponentDecoder(Registries.bundled());

    /**
     * Tests that the network adapter that points to the TCG registry, will show its class, its
     * PCI vendor and device IDs by name, and its MAC address with the organization of its IEEE OUI below it.
     *
     * @throws Exception if the test pattern cannot be read
     */
    @Test
    public void tcgComponentShowsPciIdsByName() throws Exception {
        ComponentDisplay display = ComponentDisplay.of(component("/validation/generated/pc20_base_ac.pem",
                "00090002"), DECODER);

        assertEquals("TCG", display.registry());
        assertEquals("Network Adapter › Ethernet Adapter", display.componentClass());
        assertEquals(List.of(
                new ComponentDisplay.Field("Manufacturer", "Intel Corporation", null),
                new ComponentDisplay.Field("Model", "I210 Gigabit Network Connection", null),
                new ComponentDisplay.Field("Revision", "03", null),
                new ComponentDisplay.Field("Ethernet MAC address", "F4:4D:30:62:B6:D1",
                        "IEEE OUI: Elitegroup Computer Systems Co.,Ltd.")), display.fields());
    }

    /**
     * Tests that a component of Platform Certificate 1.0, which has no class, shows its fields without a registry or
     * class.
     *
     * @throws Exception if the test pattern cannot be read
     */
    @Test
    public void componentWithoutClass() throws Exception {
        List<ComponentResult> components = PlatformComponentResults.build(platformCredential(
                "/validation/platform_credentials/plat_cert1.pem"));
        ComponentDisplay display = ComponentDisplay.of(components.getFirst(), DECODER);

        assertNull(display.registry());
        assertNull(display.componentClass());
        assertEquals("Manufacturer", display.fields().getFirst().label());
    }

    /**
     * Tests a sample of the PCIe-based Component Class Registry, Appendix A: the class by name, the vendor and device
     * by name, and the subsystem and Vital Product Data below them.
     */
    @Test
    public void pcieComponentShowsOtherPartsBelowTheValue() {
        ComponentDisplay display = ComponentDisplay.decoded(DECODER.decode(new ComponentFields(
                new ASN1ObjectIdentifier("2.23.133.18.3.4"), "00020000", "8086:8086:Sample VPD Manufacturer",
                "1533:0000:Sample VPD Part Number", null, null, null, List.of())));

        assertEquals("PCIe", display.registry());
        assertEquals("Network controller › Ethernet controller", display.componentClass());
        assertEquals(new ComponentDisplay.Field("Manufacturer", "Intel Corporation",
                        "Subsystem vendor: Intel Corporation · VPD manufacturer: Sample VPD Manufacturer"),
                display.fields().get(0));
        assertEquals("I210 Gigabit Network Connection", display.fields().get(1).value());
    }

    /**
     * Tests that a class value the registry data does not name shows as hex digits.
     */
    @Test
    public void unknownClassShowsItsValue() {
        ComponentDisplay display = ComponentDisplay.decoded(DECODER.decode(new ComponentFields(
                new ASN1ObjectIdentifier("2.23.133.18.3.1"), "7FFF7FFF", "Sample", "Sample", null, null, null,
                List.of())));

        assertEquals("TCG", display.registry());
        assertEquals("Class 7FFF7FFF", display.componentClass());
    }

    private static ComponentResult component(final String certificate, final String classValue) throws Exception {
        return PlatformComponentResults.build(platformCredential(certificate)).stream()
                .filter(component -> classValue.equals(component.getComponentClassValue()))
                .findFirst()
                .orElseThrow();
    }

    private static PlatformCredential platformCredential(final String resource) throws Exception {
        return new PlatformCredential(Path.of(Objects.requireNonNull(
                ComponentDisplayTest.class.getResource(resource)).toURI()));
    }
}
