package io.github.wistefan.mapping;

import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import org.fiware.ngsi.model.PolygonDefinitionVO;
import org.fiware.ngsi.model.PositionArrayDefinitionVO;
import org.fiware.ngsi.model.PositionDefinitionVO;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.deser.std.StdDeserializer;

/**
 * Deserializes a single GeoQuery coordinate element by its array depth, since the generated types are
 * deduction-ambiguous. Elements of other shapes, including empty arrays, are rejected as input mismatch.
 */
public class GeoQueryCoordinateDeserializer extends StdDeserializer<GeoQueryCoordinatesInnerVO> {

	private static final int INVALID_DEPTH = -1;
	private static final int NUMBER_DEPTH = 0;
	private static final int POSITION_DEPTH = 1;
	private static final int POSITION_ARRAY_DEPTH = 2;
	private static final int POLYGON_DEPTH = 3;

	public GeoQueryCoordinateDeserializer() {
		super(GeoQueryCoordinatesInnerVO.class);
	}

	@Override
	public GeoQueryCoordinatesInnerVO deserialize(JsonParser p, DeserializationContext ctxt) {
		JsonNode node = ctxt.readTree(p);
		return switch (depth(node)) {
			case NUMBER_DEPTH -> new GeoQueryNumericCoordinate(node.numberValue());
			case POSITION_DEPTH -> ctxt.readTreeAsValue(node, PositionDefinitionVO.class);
			// LineStringDefinitionVO has the same shape, rings are the only array-of-positions a GeoQuery needs
			case POSITION_ARRAY_DEPTH -> ctxt.readTreeAsValue(node, PositionArrayDefinitionVO.class);
			case POLYGON_DEPTH -> ctxt.readTreeAsValue(node, PolygonDefinitionVO.class);
			default -> ctxt.reportInputMismatch(this, "Unsupported GeoQuery coordinate: %s", node);
		};
	}

	/**
	 * Array nesting depth of a node whose leaves are all numbers at the same depth, INVALID_DEPTH otherwise.
	 */
	private static int depth(JsonNode node) {
		if (node == null) {
			return INVALID_DEPTH;
		}
		if (node.isNumber()) {
			return NUMBER_DEPTH;
		}
		// checked before the elements, so that an empty array cannot pass vacuously
		if (!node.isArray() || node.isEmpty()) {
			return INVALID_DEPTH;
		}
		int elementDepth = INVALID_DEPTH;
		for (JsonNode element : node.values()) {
			int depth = depth(element);
			if (depth == INVALID_DEPTH || (elementDepth != INVALID_DEPTH && depth != elementDepth)) {
				return INVALID_DEPTH;
			}
			elementDepth = depth;
		}
		return elementDepth + 1;
	}
}
