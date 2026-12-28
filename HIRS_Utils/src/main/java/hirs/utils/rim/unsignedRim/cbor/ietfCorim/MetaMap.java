package hirs.utils.rim.unsignedRim.cbor.ietfCorim;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.cbor.CBORMapper;
import hirs.utils.signature.cose.Cbor.CborBstr;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.io.ByteArrayInputStream;
import java.text.Format;
import java.text.SimpleDateFormat;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Map;

/**
 * Class pertaining to a {@code corim-meta-map}. Defined in Section 4.2.2 of the IETF CoRIM specification.
 */
@Setter @Getter
public class MetaMap {
    @Getter(AccessLevel.NONE) @Setter(AccessLevel.NONE)
    private JsonNode rootNode = null;
    private String signerName = "";
    private String signerUri = "";
    private long notBefore = 0;
    private String notBeforeStr = "";
    private long notAfter = 0;
    private String notAfterStr = "";

    /**
     * Process corim-signer-map. Defined in section 4.2.2.1 of the IETF Corim spec.
     * @param mapData a CBOR-encoded byte array representing a {@code corim-meta-map}
     */
    public MetaMap(final byte[] mapData) {
        ObjectMapper mapper = CBORMapper.builder().build();
        Format format = new SimpleDateFormat("MM/dd/yyyy HH:mm:ss");
        ZonedDateTime dateTime = null;
        try {
            byte[] map = CborBstr.removeByteStringIfPresent(mapData);
            Map<String, Object> parsedData = mapper.readValue(new ByteArrayInputStream(map), Map.class);
            rootNode = mapper.readTree(map);
            signerName = rootNode.path("0").get("0").stringValue(null); // Signer Name
            if (rootNode.path("0").get("1") != null) {
                signerUri = rootNode.path("0").get("1").stringValue(null); // Signer URI
            }
            if (rootNode.path("1").get("0") != null) {  // not before
                notBefore = rootNode.path("1").get("0").longValue();
                Date date = new Date(notBefore * 1000);
                notBeforeStr = format.format(date);
            }
            if (rootNode.path("1").get("1") != null) {  // not before
                notAfter = rootNode.path("1").get("1").longValue();
                Date date = new Date(notAfter * 1000);
                notAfterStr = format.format(date);
            }

        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }

    }
}
