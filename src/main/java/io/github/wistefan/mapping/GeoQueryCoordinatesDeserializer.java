package io.github.wistefan.mapping;

import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.deser.std.StdDeserializer;

import java.util.List;

/**
 * Deserializes GeoQuery coordinates from an array or from its serialized String form (ETSI GS CIM 009 allows both).
 * Elements go through {@link GeoQueryCoordinateDeserializer}; the value is always written back as an array.
 */
public class GeoQueryCoordinatesDeserializer extends StdDeserializer<List<GeoQueryCoordinatesInnerVO>> {

	public GeoQueryCoordinatesDeserializer() {
		super(List.class);
	}

	@Override
	public List<GeoQueryCoordinatesInnerVO> deserialize(JsonParser p, DeserializationContext ctxt) {
		JsonNode coordinates = switch (p.currentToken()) {
			case START_ARRAY -> ctxt.readTree(p);
			case VALUE_STRING -> parseString(p.getString(), ctxt);
			default -> ctxt.reportInputMismatch(this, "GeoQuery coordinates have to be an array or a string, got %s.",
					p.currentToken());
		};
		if (coordinates == null || !coordinates.isArray()) {
			return ctxt.reportInputMismatch(this, "GeoQuery coordinates string is not an array: %s", coordinates);
		}
		JavaType listType = ctxt.getTypeFactory().constructCollectionType(List.class, GeoQueryCoordinatesInnerVO.class);
		return ctxt.readTreeAsValue(coordinates, listType);
	}

	private JsonNode parseString(String text, DeserializationContext ctxt) {
		JsonNode node;
		boolean trailingContent;
		// only the parse is guarded, so the mismatches reported below keep their own message
		try (JsonParser parser = ctxt.createParser(text)) {
			node = ctxt.readTree(parser);
			trailingContent = parser.nextToken() != null;
		} catch (JacksonException e) {
			return ctxt.reportInputMismatch(this, "GeoQuery coordinates string is not valid JSON: %s (%s)", text,
					e.getOriginalMessage());
		}
		if (trailingContent) {
			return ctxt.reportInputMismatch(this, "Trailing content in GeoQuery coordinates string: %s", text);
		}
		return node;
	}
}
