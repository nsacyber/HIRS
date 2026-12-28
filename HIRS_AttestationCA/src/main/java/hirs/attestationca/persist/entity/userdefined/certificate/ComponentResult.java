package hirs.attestationca.persist.entity.userdefined.certificate;

import hirs.attestationca.persist.entity.ArchivableEntity;
import hirs.attestationca.persist.entity.userdefined.certificate.attributes.ComponentAddress;
import hirs.attestationca.persist.entity.userdefined.certificate.attributes.V2.AttributeStatus;
import hirs.attestationca.persist.entity.userdefined.certificate.attributes.ComponentClass;
import hirs.utils.enums.DeviceInfoEnums;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Lob;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.bouncycastle.asn1.ASN1Encoding;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.x509.GeneralName;
import paccor.tcg.credential.BooleanTrait;
import paccor.tcg.credential.CertificateIdentifierTrait;
import paccor.tcg.credential.ComponentClassTrait;
import paccor.tcg.credential.NetworkMACTrait;
import paccor.tcg.credential.StatusTrait;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.TraitCollection;
import paccor.tcg.credential.TraitMap;
import paccor.tcg.credential.URITrait;

import java.io.IOException;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A component result is a DO to hold the status of a component validation status.  This will
 * also be used to display this common information on the certificate details page.
 */
@Getter
@Entity
@EqualsAndHashCode(callSuper = false)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ComponentResult extends ArchivableEntity implements Cloneable {

    /**
     * String value for the Manufacturer title.
     */
    public static final String ATTRIBUTE_MANUFACTURER = "Manufacturer";

    /**
     * String value for the Model title.
     */
    public static final String ATTRIBUTE_MODEL = "Model";

    /**
     * String value for the Serial title.
     */
    public static final String ATTRIBUTE_SERIAL = "Serial";

    /**
     * String value for the revision title.
     */
    public static final String ATTRIBUTE_REVISION = "Revision";

    /**
     * Embedded component info.
     */
    @Setter
    private String manufacturer;

    @Setter
    private String model;

    @Setter
    private String serialNumber;

    @Setter
    private String revisionNumber;

    private boolean fieldReplaceable = false;

    // this is a string because component class doesn't inherit serializable.
    @Setter
    private String componentClassValue;

    private String componentClassRegistry;

    private String componentClassStr;

    private String componentClassToolTipStr;

    private String componentClassRegistryType;

    private AttributeStatus attributeStatus;

    private String componentAddress;

    private boolean version2 = false;

    /**
     * The platform configuration version the component came from:
     *   1 (platformConfiguration),
     *   2 (platformConfiguration-v2, Platform Certificate 1.1), or
     *   3 (platformConfiguration-v3, Platform Certificate 2.x).
     */
    @Column
    private int configVersion;

    /**
     * The component's traits, as paccor canonicalizes them (DER of a TraitMap).
     * Null for a result built from a HIRS component identifier instead of traits.
     */
    @Lob
    @JsonIgnore
    @Column(columnDefinition = "BLOB")
    private byte[] traits;

    @Setter
    private boolean delta = false;

    @Setter
    private boolean failedValidation;

    private String certificateType;

    private String issuerDN;

    private String certificateSerialNumber;

    private String boardSerialNumber;

    private String uniformResourceIdentifier;

    /**
     * Constructor from a component's canonical traits (paccor's PlatformConfigurationV3 form), for any platform
     * configuration version. A field the component does not state is "Not Specified", as for the other constructors.
     *
     * @param boardSerialNumber       associated platform certificate's platform serial number
     * @param certificateSerialNumber serial number of the platform certificate
     * @param certificateType         type of the platform certificate (Base, Delta, Rebase)
     * @param component               the component's canonical traits
     * @param configVersion           the platform configuration version the component came from (1, 2 or 3)
     * @throws IOException if the traits cannot be encoded
     */
    public ComponentResult(final String boardSerialNumber, final String certificateSerialNumber,
                           final String certificateType, final TraitMap component, final int configVersion)
            throws IOException {
        TraitCollection componentTraits = TraitCollection.from(component);
        this.boardSerialNumber = boardSerialNumber;
        this.certificateSerialNumber = certificateSerialNumber;
        this.certificateType = certificateType;
        this.configVersion = configVersion;
        this.version2 = configVersion >= 2;
        this.traits = component.getEncoded(ASN1Encoding.DER);

        this.manufacturer = stringTrait(componentTraits, TCGObjectIdentifier.tcgTrCatComponentManufacturer);
        this.model = stringTrait(componentTraits, TCGObjectIdentifier.tcgTrCatComponentModel);
        this.serialNumber = stringTrait(componentTraits, TCGObjectIdentifier.tcgTrCatComponentSerial);
        this.revisionNumber = stringTrait(componentTraits, TCGObjectIdentifier.tcgTrCatComponentRevision);
        this.fieldReplaceable = componentTraits.stream()
                .filter(BooleanTrait.class::isInstance)
                .map(BooleanTrait.class::cast)
                .filter(trait -> TCGObjectIdentifier.tcgTrCatComponentFieldReplaceable.equals(trait.getTraitCategory()))
                .findFirst()
                .map(trait -> trait.getTraitValue().isTrue())
                .orElse(false);
        this.componentAddress = componentTraits.stream()
                .filter(NetworkMACTrait.class::isInstance)
                .map(NetworkMACTrait.class::cast)
                .map(NetworkMACTrait::getTraitValue)
                .map(address -> String.format("%s:%s;", ComponentAddress.typeLabel(address.getAddressType()),
                        address.getAddressValue().getString()))
                .collect(Collectors.joining());

        // A v1 component has no component class.
        if (this.version2) {
            componentTraits.stream()
                    .filter(ComponentClassTrait.class::isInstance)
                    .map(ComponentClassTrait.class::cast)
                    .findFirst()
                    .ifPresent(trait -> {
                        ComponentClass componentClass = new ComponentClass(trait.getTraitRegistry().getId(),
                                trait.getTraitValue().toString());
                        this.componentClassValue = componentClass.getComponentIdentifier();
                        this.componentClassRegistry = componentClass.getRegistryOid();
                        this.componentClassStr = componentClass.toString();
                        this.componentClassToolTipStr = componentClass.getComponentToolTipStr();
                        this.componentClassRegistryType = componentClass.getRegistryType();
                    });
        }
        this.attributeStatus = componentTraits.stream()
                .filter(StatusTrait.class::isInstance)
                .map(StatusTrait.class::cast)
                .findFirst()
                .map(trait -> AttributeStatus.values()[trait.getTraitValue().getEnum().getValue()])
                .orElse(null);

        Optional<CertificateIdentifierTrait> platformCert = componentTraits.stream()
                .filter(CertificateIdentifierTrait.class::isInstance)
                .map(CertificateIdentifierTrait.class::cast)
                .findFirst();
        platformCert.ifPresent(trait -> {
            this.issuerDN = Optional.ofNullable(trait.getTraitValue().getGenericCertIdentifier())
                    .map(issuerSerial -> issuerSerial.getIssuer().getNames())
                    .filter(names -> names.length > 0)
                    .map(names -> names[0])
                    .map(GeneralName::toString)
                    .orElse(null);
            componentTraits.stream()
                    .filter(URITrait.class::isInstance)
                    .map(URITrait.class::cast)
                    .findFirst()
                    .ifPresent(uri -> this.uniformResourceIdentifier =
                            uri.getTraitValue().getUniformResourceIdentifier().toString());
        });
    }

    private static String stringTrait(final TraitCollection traits,
                                      final ASN1ObjectIdentifier category) {
        return traits.firstStringWithCategory(category).orElse(DeviceInfoEnums.NOT_SPECIFIED);
    }

    /**
     * The component's canonical traits, decoded from the stored encoding.
     *
     * @return the traits, or null for a result built from a HIRS component identifier instead of traits
     */
    @JsonIgnore
    public TraitMap getTraitMap() {
        return traits == null ? null : TraitMap.getInstance(ASN1Sequence.getInstance(traits));
    }

    /**
     * This method is only used by the certificate-details.html page. This
     * method splits the compiled string of addresses into the component address
     * object for display on the html page.
     *
     * @return a collection of component addresses.
     */
    public List<ComponentAddress> getComponentAddresses() {
        List<ComponentAddress> addresses = new LinkedList<>();
        ComponentAddress address;
        if (componentAddress != null && !componentAddress.isEmpty()) {
            for (String s : componentAddress.split(";", 0)) {
                address = new ComponentAddress();
                // the value may hold colons, as a MAC address does
                String[] typeAndValue = s.split(":", 2);
                address.setAddressTypeString(typeAndValue[0]);
                address.setAddressValueString(typeAndValue.length > 1 ? typeAndValue[1] : "");
                addresses.add(address);
            }
        }
        return addresses;
    }

    /**
     * Returns a hash code that is associated with common fields for components.
     *
     * @return int value of the elements
     */
    public int hashCommonElements() {
        return Objects.hash(manufacturer,
                model, serialNumber, revisionNumber, componentClassValue.toUpperCase(),
                componentClassRegistry);
    }

    /**
     * The string method for log entries.
     *
     * @return a string for the component result
     */
    public String toString() {
        return String.format("ComponentResult: serialNumber=[%s] "
                        + "manufacturer=[%s] model=[%s] componentClass=[%s] componentClassRegistry=[%s]",
                serialNumber, manufacturer, model, componentClassValue, componentClassRegistry);
    }

    /**
     * Clones this Component Result object.
     *
     * @return a deep copy of this Component Result object
     * @throws CloneNotSupportedException if there are any issues cloning the class' primitive types
     */
    @Override
    public ComponentResult clone() throws CloneNotSupportedException {
        try {
            return (ComponentResult) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new CloneNotSupportedException("Cannot clone Component Result");
        }
    }
}
