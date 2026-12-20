package hirs.utils.rim.unsignedRim.cbor.tcgCompRimCoswid;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.cbor.CBORMapper;
import hirs.utils.rim.unsignedRim.cbor.ietfCoswid.CoswidItems;
import hirs.utils.rim.unsignedRim.cbor.ietfCoswid.CoswidParser;
import hirs.utils.signature.cose.Cbor.CborTagProcessor;
import lombok.Getter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;

/**
 * Class for parsing a CBor encoded object that complies with the TCG Component Rim specification.
 * Processes TCG Defined Software-Meta attributes.
 */
public class TcgCompRimCoswidParser extends CoswidParser {

    /**
     * Holds the TCG Component RIM Coswid.
     */
    @Getter
    private TcgCompRimCoswid tcRim = new TcgCompRimCoswid();

    /**
     * Parses a TCG Component RIM Coswid (cbor data).
     * @param cborData the cbor bytes to parse
     * @throws IOException if an issue occur when updating cbor data
     */
    public TcgCompRimCoswidParser(final byte[] cborData) throws IOException {
        super();
        byte[] untaggedCbor = null;
        CborTagProcessor tparse = new CborTagProcessor(cborData);
        // Check for a Coswid tag and remove if found
        if (tparse.isCoswid()) {
            untaggedCbor = tparse.getContent();
        } else {
            untaggedCbor = cborData;
        }
        ObjectMapper mapper = CBORMapper.builder().build();
        try {
            parsedData = mapper.readValue(new ByteArrayInputStream(untaggedCbor), Map.class);
            rootNode = mapper.readTree(untaggedCbor);
        } catch (JacksonException e) {
            throw new IOException(e.getMessage(), e);
        }

        // point the base parser's target at tcRim so standard CoSWID fields
        // land on the same object as the TCG extensions, then run both init passes
        this.coswid = tcRim;
        initParser(untaggedCbor);
        initTcgRimCoswidParser(untaggedCbor);
    }

    /**
     * Parses a byte array of a CBOR-encoded CoSWID object and populates associated member variables
     * belonging specifically to TCG Component RIM Coswid.
     * @param cborData the cbor byte string to process
     */
    protected void initTcgRimCoswidParser(final byte[] cborData) {
        JsonNode extension = rootNode.path(Integer.toString(CoswidItems.SOFTWARE_META_INT))
                .path(Integer.toString(TcgCompRimCoswid.CRIM_TCG_COMPONENT_RIM_SW_META_INT));
        tcRim.setCrimBindingSpec(extension
                .path(Integer.toString(tcRim.CRIM_BINDING_SPEC_INT)).asString(""));
        tcRim.setCrimBindingSpecVersion(extension
                .path(Integer.toString(tcRim.CRIM_BINDING_SPEC_VERSION_INT)).asString(""));
        tcRim.setCrimPayloadType(extension
                .path(Integer.toString(tcRim.CRIM_PAYLOAD_TYPE_INT)).asString(""));
        tcRim.setCrimComponentManufacturer(extension
                .path(Integer.toString(tcRim.CRIM_COMPONENT_MANUFACTURER_INT)).asString(""));
        tcRim.setCrimComponentManufacturerId(extension
                .path(Integer.toString(tcRim.CRIM_COMPONENT_MANUFACTURER_ID_INT)).asString(""));
    }

}
