package hirs.attestationca.persist.entity.userdefined.certificate.attributes;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import paccor.tcg.credential.TCGObjectIdentifier;

import java.util.Map;
import java.util.Optional;

/**
 * A component address (a MAC address) as the certificate details page shows it.
 * paccor reads the address from the certificate.
 */
@Getter
@Setter
@NoArgsConstructor
public class ComponentAddress {

    private static final Map<ASN1ObjectIdentifier, String> TYPE_LABELS = Map.of(
            TCGObjectIdentifier.tcgAddressEthernetMac, "ethernet mac",
            TCGObjectIdentifier.tcgAddressWlanMac, "wlan mac",
            TCGObjectIdentifier.tcgAddressBluetoothMac, "bluetooth mac");

    private String addressTypeString;

    private String addressValueString;

    /**
     * The text for an address type.
     *
     * @param addressType the address type OID
     * @return ethernet mac, wlan mac, bluetooth mac, or unknown mac
     */
    public static String typeLabel(final ASN1ObjectIdentifier addressType) {
        return Optional.ofNullable(addressType).map(TYPE_LABELS::get).orElse("unknown mac");
    }
}
