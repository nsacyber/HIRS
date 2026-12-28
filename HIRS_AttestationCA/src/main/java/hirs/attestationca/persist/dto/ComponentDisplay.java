package hirs.attestationca.persist.dto;

import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import paccor.normalization.decode.ComponentDecoder;
import paccor.normalization.decode.DecodedComponent;
import paccor.normalization.decode.DecodedField;
import paccor.normalization.decode.FieldPart;
import paccor.normalization.registry.ComponentClassRegistry;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the certificate details page shows of a platform certificate component. Component class registry
 * specifications define any translation. Its stored values are unchanged. The page lists the original data in the
 * component's "All traits" table.
 *
 * @param registry       the component class registry by short name, such as PCIe; null for a component without a
 *                       component class
 * @param componentClass the component class by name, such as "Network Adapter › Ethernet Adapter"; null for a
 *                       component without a class
 * @param fields         the identity fields, decoded, in the order shown
 */
public record ComponentDisplay(String registry, String componentClass, List<Field> fields) {

    private static final String CLASS_SEPARATOR = " › ";

    private static final String PART_SEPARATOR = " · ";

    /**
     * Defensive copy of the fields.
     */
    public ComponentDisplay {
        fields = List.copyOf(fields);
    }

    /**
     * Decodes a component result's traits for display.
     *
     * @param component the component result
     * @return the display; empty for a result without traits
     */
    public static ComponentDisplay of(final ComponentResult component) {
        return of(component, ComponentDecoder.shared());
    }

    /**
     * Decodes a component result's traits for display.
     *
     * @param component the component result
     * @param decoder   the decoder, with the registry data to name values with
     * @return the display; empty for a result without traits
     */
    public static ComponentDisplay of(final ComponentResult component, final ComponentDecoder decoder) {
        return Optional.ofNullable(component.getTraitMap())
                .map(decoder::decode)
                .map(ComponentDisplay::decoded)
                .orElseGet(() -> new ComponentDisplay(null, null, List.of()));
    }

    /**
     * The display of a decoded component. A field shows its part that best identifies the component, by name when the
     * registry data has one, with its other parts below it.
     *
     * @param decoded the decoded component
     * @return the display
     */
    static ComponentDisplay decoded(final DecodedComponent decoded) {
        String registry = decoded.registry().map(ComponentClassRegistry::shortName)
                .orElseGet(() -> Optional.ofNullable(decoded.registryOid()).map(Object::toString).orElse(null));
        String componentClass = decoded.classNames().isEmpty()
                ? Optional.ofNullable(decoded.classValue()).map(value -> "Class " + value).orElse(null)
                : String.join(CLASS_SEPARATOR, decoded.classNames());
        Stream<Field> identity = decoded.fields().stream()
                .flatMap(field -> field.primaryPart().map(primary -> new Field(field.label(), primary.readable(),
                        detail(field))).stream());
        Stream<Field> classParts = decoded.classParts().stream()
                .filter(part -> !part.isEmpty())
                .map(part -> new Field(part.label(), part.readable(), null));
        return new ComponentDisplay(registry, componentClass, Stream.concat(identity, classParts).toList());
    }

    /**
     * The other parts of a field that hold a value.
     *
     * @param field the field
     * @return the parts; null if there are none
     */
    private static String detail(final DecodedField field) {
        List<FieldPart> others = field.otherParts();
        return others.isEmpty() ? null : others.stream()
                .map(part -> part.label() + ": " + part.readable())
                .collect(Collectors.joining(PART_SEPARATOR));
    }

    /**
     * One labeled field of a component.
     *
     * @param label  the field name, such as Manufacturer
     * @param value  the decoded value
     * @param detail the other parts of the field, shown below the value, such as a subsystem vendor; null for none
     */
    public record Field(String label, String value, String detail) {
    }
}
