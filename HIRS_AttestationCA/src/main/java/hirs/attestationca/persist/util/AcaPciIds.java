package hirs.attestationca.persist.util;

import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import paccor.normalization.pci.PciIdsRegistry;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Translates PCI vendor and device IDs in platform certificate components to names for display, with paccor's PCI IDs
 * registry: the same pci.ids data paccor's component matching uses (paccor's bundled copy, or the file the
 * {@code PCI_IDS_PATH} system property names).
 */
public final class AcaPciIds {

    private static final Pattern PCI_ID = Pattern.compile("^[0-9A-Fa-f]{4}$");

    private AcaPciIds() {
    }

    /**
     * Translates the PCI IDs of each component result.
     *
     * @param componentResults the component results, possibly null
     * @return the same component results, translated. If componentResults is null, the list is empty.
     */
    public static List<ComponentResult> translateResults(final List<ComponentResult> componentResults) {
        return Optional.ofNullable(componentResults).orElse(List.of()).stream()
                .map(AcaPciIds::translateResult)
                .toList();
    }

    /**
     * Replaces a component's manufacturer and model with the PCI vendor and device names when they are four digit
     * hex IDs that pci.ids knows. Any other value is left as it is.
     *
     * @param componentResult the component result, changed in place
     * @return the component result
     */
    public static ComponentResult translateResult(final ComponentResult componentResult) {
        if (componentResult != null) {
            final String vendorId = componentResult.getManufacturer();
            componentResult.setModel(translateDevice(vendorId, componentResult.getModel()));
            componentResult.setManufacturer(translateVendor(vendorId));
        }
        return componentResult;
    }

    /**
     * The PCI vendor name for a vendor ID.
     *
     * @param manufacturer the manufacturer, possibly a four digit hex vendor ID
     * @return the vendor name, or the manufacturer unchanged when it is not a known vendor ID
     */
    public static String translateVendor(final String manufacturer) {
        return pciId(manufacturer)
                .flatMap(PciIdsRegistry.get()::vendorName)
                .filter(name -> !name.isBlank())
                .orElse(manufacturer);
    }

    /**
     * The PCI device name for a vendor and device ID.
     *
     * @param manufacturer the manufacturer, possibly a four digit hex vendor ID
     * @param model        the model, possibly a four digit hex device ID
     * @return The device name if given a known vendor and device id. Otherwise, the model unchanged.
     */
    public static String translateDevice(final String manufacturer, final String model) {
        return pciId(manufacturer)
                .flatMap(vendorId -> pciId(model)
                        .flatMap(deviceId -> PciIdsRegistry.get().deviceName(vendorId, deviceId)))
                .filter(name -> !name.isBlank())
                .orElse(model);
    }

    private static Optional<String> pciId(final String value) {
        return Optional.ofNullable(value).map(String::trim).filter(id -> PCI_ID.matcher(id).matches());
    }
}
