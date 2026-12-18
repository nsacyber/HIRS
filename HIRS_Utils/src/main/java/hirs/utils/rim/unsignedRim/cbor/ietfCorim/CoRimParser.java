package hirs.utils.rim.unsignedRim.cbor.ietfCorim;

import com.authlete.cbor.CBORByteArray;
import com.authlete.cbor.CBORDecoder;
import com.authlete.cbor.CBORInteger;
import com.authlete.cbor.CBORItem;
import com.authlete.cbor.CBORItemList;
import com.authlete.cbor.CBORLong;
import com.authlete.cbor.CBORPairList;
import com.authlete.cbor.CBORString;
import com.authlete.cbor.CBORTaggedItem;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import hirs.utils.rim.unsignedRim.cbor.ietfCorim.comid.Comid;
import hirs.utils.rim.unsignedRim.cbor.ietfCoswid.Coswid;
import hirs.utils.rim.unsignedRim.cbor.ietfCoswid.CoswidParser;
import hirs.utils.rim.unsignedRim.common.IanaHashAlg;
import hirs.utils.rim.unsignedRim.common.measurement.Measurement;
import hirs.utils.rim.unsignedRim.common.measurement.MeasurementType;
import hirs.utils.signature.cose.Cbor.CborTagProcessor;

import java.io.IOException;
import java.text.Format;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Class that parses a Cbor encoded CoRim object. CoRims are defined by IETF. Current version of spec is:
 * https://datatracker.ietf.org/doc/draft-ietf-rats-corim/
 * <p>
 * Note that when document becomes an approved specification, a rfc number will be assigned
 * and this link will change.
 */
public class CoRimParser extends CoRim {
    protected List<Comid> comidList = new ArrayList<>();
    protected List<Coswid> coswidList = new ArrayList<>();
    List<Object[]> dependentRims = new ArrayList<>();
    /**
     * Contains a list of measurements pertaining to various objects within the CoRIM (CoMID, CoSWID, etc.).
     * Populated after construction and parsing.
     */
    List<Measurement> measurements = new ArrayList<>();

    /**
     * Constructor used to parse Cbor Encoded Corim data.
     *
     * @param corimData byte arra holding the cbor encoded corim data
     */
    public CoRimParser(final byte[] corimData) {
        String status = "Decoding CoRIM map";
        final Format format = new SimpleDateFormat("MM/dd/yyyy HH:mm:ss");
        try {
            final CBORDecoder cborDecoder = new CBORDecoder(corimData);
            CBORItem corimObject = cborDecoder.next();
            if (cborDecoder.next() != null) {
                throw new IllegalArgumentException("Expected a single CoRIM CBOR item");
            }
            if (corimObject instanceof CBORTaggedItem taggedCorim) {
                if (taggedCorim.getTagNumber().longValue() != TAGGED_CORIM_MAP) {
                    throw new IllegalArgumentException("Expected unsigned CoRIM tag");
                }
                corimObject = taggedCorim.getTagContent();
            }
            if (!(corimObject instanceof CBORPairList corimItems)) {
                throw new IllegalArgumentException("CoRIM content must be a map");
            }
            requireUniqueKeys(corimItems);
            status = "Processing CoRIM id";
            final var idPair = corimItems.findByKey(CoRimItems.CORIM_ID_TYPE_CHOICE_INT);
            if (idPair == null) {
                throw new IllegalArgumentException("CoRIM id is required");
            }
            final CBORItem idItem = idPair.getValue();
            if (idItem instanceof CBORString) {
                setId((String) idItem.parse());
            } else if (idItem instanceof CBORByteArray) {
                final byte[] uuidBytes = (byte[]) idItem.parse();
                if (uuidBytes.length != 16) {
                    throw new IllegalArgumentException("Binary CoRIM id must contain exactly 16 bytes");
                }
                setId(CborTagProcessor.bytesToUUID(uuidBytes).toString());
            } else {
                throw new IllegalArgumentException("CoRIM id must be text or an untagged 16-byte UUID");
            }

            status = "Processing CoRIM tags";
            final var tagsPair = corimItems.findByKey(CoRimItems.CONCISE_TAG_TYPE_CHOICE_INT);
            if (tagsPair == null || !(tagsPair.getValue() instanceof CBORItemList tagList)
                    || tagList.getItems().isEmpty()) {
                throw new IllegalArgumentException("CoRIM tags must be a nonempty array");
            }
            for (CBORItem tagItem : tagList.getItems()) {
                if (!(tagItem instanceof CBORTaggedItem conciseTag)) {
                    throw new IllegalArgumentException("Concise tag must be tagged bytes");
                }
                final long tagNumber = conciseTag.getTagNumber().longValue();
                if (tagNumber != TAGGED_CONCISE_SWID_TAG && tagNumber != TAGGED_CONCISE_MID_TAG
                        && tagNumber != TAGGED_CONCISE_TL_TAG) {
                    throw new IllegalArgumentException("Unsupported concise tag: " + tagNumber);
                }
                final CBORItem tagContent = conciseTag.getTagContent();
                final byte[] content;
                if (tagContent instanceof CBORByteArray) {
                    content = (byte[]) tagContent.parse();
                } else {
                    throw new IllegalArgumentException("Concise tag " + tagNumber
                            + " must wrap a byte string containing a map");
                }
                final CBORDecoder contentDecoder = new CBORDecoder(content);
                if (!(contentDecoder.next() instanceof CBORPairList) || contentDecoder.next() != null) {
                    throw new IllegalArgumentException("Concise tag " + tagNumber
                            + " byte string must contain a single CBOR map");
                }
                setCorimTag((int) tagNumber);
                if (tagNumber == TAGGED_CONCISE_SWID_TAG) {
                    coswidList.add(new CoswidParser(content).getCoswid());
                } else if (tagNumber == TAGGED_CONCISE_MID_TAG) {
                    comidList.add(new Comid(content));
                } else {
                    throw new IllegalArgumentException("CoTL data (CBOR tag 508) is not currently supported");
                }
            }

            final Map<Object, Object> corimMap = corimItems.parse();
            status = "Process CoRim dependent-rims";
            final List<?> dependentRimMaps = (List<?>) corimMap.get(CoRimItems.CORIM_LOCATOR_MAP_INT);
            if (dependentRimMaps != null) {
                for (final Object locatorItem : dependentRimMaps) {
                    final Map<?, ?> locator = (Map<?, ?>) locatorItem;
                    final String uri = locator.get(0) == null ? null : locator.get(0).toString();
                    int uriDigestAlg = 0;
                    byte[] uriDigest = null;
                    if (locator.get(1) != null) {
                        final List<?> thumbprint = (List<?>) locator.get(1);
                        uriDigestAlg = ((Number) thumbprint.get(0)).intValue();
                        uriDigest = ((byte[]) thumbprint.get(1)).clone();
                    }
                    if (uri != null) {
                        dependentRims.add(new Object[] {uri, uriDigestAlg, uriDigest});
                    }
                }
            }
            status = "Processing CoRim profile";
            final Object profileValue = corimMap.get(CoRimItems.PROFILE_TYPE_CHOICE_INT);
            if (profileValue instanceof String) {
                setProfile((String) profileValue);
            }
            status = "Process CoRim validity-map";
            final Map<?, ?> validityMap = (Map<?, ?>) corimMap.get(CoRimItems.VALIDITY_MAP_INT);
            if (validityMap != null) {
                if (validityMap.get(0) != null) { // not before
                    setNotBefore(((Number) validityMap.get(0)).longValue());
                    final Date date = new Date(notBefore * 1000);
                    setNotBeforeStr(format.format(date));
                }
                if (validityMap.get(1) != null) { // not after
                    setNotAfter(((Number) validityMap.get(1)).longValue());
                    final Date date = new Date(notAfter * 1000);
                    setNotAfterStr(format.format(date));
                }
            }
            status = "Processing CoRim entities";
            final List<?> entityMaps = (List<?>) corimMap.get(CoRimItems.CORIM_ENTITY_MAP_INT);
            if (entityMaps != null) {
                if (entityMaps.isEmpty()) {
                    throw new IllegalArgumentException("CoRIM entities must be nonempty when present");
                }
                // The current display model represents the first entity, but validate roles in all entities.
                final CBORItemList entityItems = (CBORItemList) corimItems
                        .findByKey(CoRimItems.CORIM_ENTITY_MAP_INT).getValue();
                for (final CBORItem entityItem : entityItems.getItems()) {
                    final CBORPairList entityMap = (CBORPairList) entityItem;
                    requireUniqueKeys(entityMap);
                    final var rolePair = entityMap.findByKey(2);
                    if (rolePair == null || !(rolePair.getValue() instanceof CBORItemList roles)
                            || roles.getItems().isEmpty()) {
                        throw new IllegalArgumentException("CoRIM entity roles must be a nonempty array");
                    }
                    for (final CBORItem role : roles.getItems()) {
                        if (!(role instanceof CBORInteger || role instanceof CBORLong)
                                || (((Number) role.parse()).longValue() != 1
                                && ((Number) role.parse()).longValue() != 2)) {
                            throw new IllegalArgumentException("Unsupported CoRIM entity role: " + role);
                        }
                    }
                }
                final Map<?, ?> corimEntityMap = (Map<?, ?>) entityMaps.get(0);
                if (corimEntityMap.get(0) != null) {
                    setEntityName(corimEntityMap.get(0).toString());
                }
                if (corimEntityMap.get(1) != null) {
                    setEntityRegId(corimEntityMap.get(1).toString());
                }
                if (corimEntityMap.get(2) != null) {
                    final List<String> roleNames = new ArrayList<>();
                    for (final Object role : (List<?>) corimEntityMap.get(2)) {
                        roleNames.add(((Number) role).intValue() == 1 ? "manifest-creator" : "manifest-signer");
                    }
                    setEntityRole(String.join(", ", roleNames));
                }
            }
        } catch (final RuntimeException | IOException e) {
            throw new IllegalArgumentException("Error parsing CoRim data: " + status + ": " + e.getMessage(), e);
        }

        // Add measurement list
        extractMeasurements();
    }

    /**
     * Rejects ambiguous maps before looking up fields or flattening their CBOR values.
     * @param map the map to check
     */
    private void requireUniqueKeys(final CBORPairList map) {
        final Set<Object> keys = new HashSet<>();
        for (final var pair : map.getPairs()) {
            if (!keys.add(pair.getKey().parse())) {
                throw new IllegalArgumentException("Duplicate CoRIM map key: " + pair.getKey());
            }
        }
    }

    /**
     * Extracts a list of measurements from various objects belonging to the CoRIM,
     * including CoSWIDs or CoMIDs.
     */
    private void extractMeasurements() {
        // CoSWIDs
        for (final Coswid cswid : coswidList) {
            measurements.addAll(cswid.getMeasurements());
        }

        // CoMIDs
        for (final Comid cmid : comidList) {
            // Start with reference triples
            // Traverse from the current reference triple -> reference claims
            // list -> mval -> digests
            final var refTripleList = cmid.getTriples().getReferenceTriples();
            for (final var refTriple : refTripleList) {
                final var currRefClaims = refTriple.getRefClaims();
                final var manufacturer = refTriple.getRefEnv().getComidClass().getVendor();
                final var model = refTriple.getRefEnv().getComidClass().getModel();
                final var index = refTriple.getRefEnv().getComidClass().getIndex();

                for (final var refClaims : currRefClaims) {
                    // Get info about version for current measured environment
                    final var envVersion = refClaims.getMval().getVersion();
                    final var serialNum = refClaims.getMval().getSerialNumber();
                    final var currDigests = refClaims.getMval().getDigests();
                    for (final var digest : currDigests) {
                        final Measurement measurement = new Measurement();
                        measurement.setMeasurementType(MeasurementType.UNKNOWN);
                        measurement.setAlg(digest.getAlg());
                        measurement.setMeasurementBytes(digest.getVal());
                        if (manufacturer != null) {
                            measurement.setManufacturer(manufacturer);
                        }
                        if (model != null) {
                            measurement.setModel(model);
                        }
                        if (index != null) {
                            measurement.setIndex(index);
                        }
                        if (envVersion != null) {
                            measurement.setRevision(envVersion.getVersion());
                        }
                        if (serialNum != null) {
                            measurement.setSerialNumber(serialNum);
                        }
                        measurements.add(measurement);
                    }
                }
            }
        }
    }

    /**
     * Provides a human-readable representation of the CoRim object.
     *
     * @return String representing the CoRIm object in human-readable form
     */
    public String toString() {
        final HexFormat hexTool = HexFormat.of();
        final String indent = "    ";
        String returnString = "";
        returnString += indent + "Corim id = " + getId() + "\n";
        returnString += indent + "Corim tag = " + getTagLabel(getCorimTag()) + " (" + getCorimTag() + ") "
                + "\n";
        // Iterate through CoMID list
        final ObjectMapper mapper = JsonMapper
                .builder()
                // Add serializer for hexadecimal byte[] printing
                .addModule(new SimpleModule().addSerializer(byte[].class, new HexByteArraySerializer()))
                .enable(SerializationFeature.INDENT_OUTPUT)
                .defaultPropertyInclusion(JsonInclude.Value.ALL_NON_NULL)
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
                .build();

        for (int currComid = 0; currComid < comidList.size(); currComid++) {
            returnString += indent + "CoMID at index " + currComid + ":" + "\n";
            try {
                returnString += mapper.writeValueAsString(comidList.get(currComid)).indent(4);
            } catch (final JsonProcessingException e) {
                throw new RuntimeException(e);
            }
        }
        if (!dependentRims.isEmpty()) {
            returnString += indent + "Dependent RIMs (manifests or related files):" + "\n";
            for (final Object[] row : dependentRims) {
                returnString += indent + indent + "Uri = " + row[0] + "\n";
                if (row[1] != null && !Objects.equals(row[1], 0)) {
                    final String hash = hexTool.formatHex((byte[]) row[2]);
                    returnString += indent + indent + "URI digest = " + hash + "\n";
                    final int alg = (int) row[1];
                    final IanaHashAlg algorithm = IanaHashAlg.getAlgFromId(alg);
                    returnString += indent + indent + indent + "URI digest Algorithm = "
                            + algorithm.getAlgName() + "\n";
                }
            }
        } // dependentRims

        // Profile
        if (!profile.isEmpty()) {
            returnString += indent + "Profile is: " + profile + "\n";
        }

        // Validity
        if ((!notBeforeStr.isEmpty()) || (!notAfterStr.isEmpty())) {
            returnString += indent + "Corim Validity:" + "\n";
        }

        if (!notBeforeStr.isEmpty()) {
            returnString += indent + indent + "notBefore: " + notBeforeStr + "\n";
        }
        if (!notAfterStr.isEmpty()) {
            returnString += indent + indent + "notAfter: " + notAfterStr + "\n";
        }

        // Process Entity Map
        if (!entityName.isEmpty()) {
            returnString += indent + "Entity Info: " + "\n";
            returnString += indent + indent + "Entity Name: " + entityName + "\n";
        }

        if (!entityRegId.isEmpty()) {
            returnString += indent + indent + "Entity Registration ID (URI): " + entityRegId + "\n";
        }

        if (!entityRole.isEmpty()) {
            returnString += indent + indent + "Entity Role: " + entityRole + "\n";
        }
        return returnString;
    }

    /**
     * Returns a copy of the measurements list.
     *
     * @return a defensive copy of the measurements list
     */
    public List<Measurement> getMeasurements() {
        return new ArrayList<>(measurements);
    }
    
    /**
     * Returns the CoMID tags nested in this CoRIM's {@code concise-tag-type-choice} (CBOR tag 506).
     *
     * @return a defensive copy of the CoMID list
     */
    public List<Comid> getComidList() {
        return new ArrayList<>(comidList);
    }

    /**
     * Returns the CoSWID tags nested in this CoRIM's {@code concise-tag-type-choice} (CBOR tag 505).
     *
     * @return a defensive copy of the CoSWID list
     */
    public List<Coswid> getCowidList() {
        return new ArrayList<>(coswidList);
    }

    /**
     * Returns the parsed {@code dependent-rims} entries as {@code [uri, digestAlgId, digestBytes]} triples.
     * <p>Note: this shadows {@link CoRim#getDependentRims()}, which is not populated by the parser.
     *
     * @return a defensive copy of the dependent-RIM locator list
     */
    public List<Object[]> getDependentRimList() {
        return new ArrayList<>(dependentRims);
    }
}
