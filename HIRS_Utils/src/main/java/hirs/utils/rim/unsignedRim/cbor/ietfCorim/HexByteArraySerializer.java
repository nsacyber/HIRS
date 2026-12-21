package hirs.utils.rim.unsignedRim.cbor.ietfCorim;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/**
 * Custom serialization helper class for Jackson printing of byte arrays.
 */
public class HexByteArraySerializer extends StdSerializer<byte[]> {
    /** Default constructor. */
    public HexByteArraySerializer() {
        super(byte[].class);
    }

    /**
     * Serializes a given byte array to hexadecimal.
     *
     * @param value The input array of bytes.
     * @param gen The {@link JsonGenerator} used for printing.
     * @param context The context used for serialization.
     */
    @Override
    public void serialize(final byte[] value, final JsonGenerator gen,
                          final SerializationContext context) {
        StringBuilder sb = new StringBuilder();
        for (byte b : value) {
            sb.append(String.format("%02x", b));
        }
        gen.writeString(sb.toString());
    }
}
