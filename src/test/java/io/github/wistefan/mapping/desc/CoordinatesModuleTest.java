package io.github.wistefan.mapping.desc;

import io.github.wistefan.mapping.GeoQueryNumericCoordinate;
import io.github.wistefan.mapping.NgsiLdMappingModule;
import org.fiware.ngsi.model.ContextSourceRegistrationVO;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import org.fiware.ngsi.model.GeoQueryVO;
import org.fiware.ngsi.model.GeometryVO;
import org.fiware.ngsi.model.LineStringDefinitionVO;
import org.fiware.ngsi.model.LineStringVO;
import org.fiware.ngsi.model.LinearRingDefinitionVO;
import org.fiware.ngsi.model.MultiLineStringVO;
import org.fiware.ngsi.model.MultiPointVO;
import org.fiware.ngsi.model.MultiPolygonVO;
import org.fiware.ngsi.model.PointVO;
import org.fiware.ngsi.model.PolygonDefinitionVO;
import org.fiware.ngsi.model.PolygonVO;
import org.fiware.ngsi.model.PositionArrayDefinitionVO;
import org.fiware.ngsi.model.PositionDefinitionVO;
import org.fiware.ngsi.model.SubscriptionVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the (de)serialization of the deduction-ambiguous coordinate VOs through the NgsiLdMappingModule.
 */
class CoordinatesModuleTest {

	private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder()
			.addModule(new NgsiLdMappingModule())
			.build();

	private static final String NEAR = "near;maxDistance==2000";
	private static final String WITHIN = "within";
	private static final String INTERSECTS = "intersects";
	private static final String GEOPROPERTY = "observationSpace";
	private static final URI SUBSCRIPTION_ID = URI.create("urn:ngsi-ld:Subscription:geo");
	private static final String POINT_ARRAY = "[8.68,49.4]";
	private static final String POLYGON_ARRAY = "[[[0,0],[0,1],[1,1],[0,0]]]";
	private static final String INVALID_JSON = "not valid JSON";
	private static final String TRAILING_CONTENT = "Trailing content";
	private static final String NOT_AN_ARRAY = "not an array";

	@DisplayName("GeoQueries are deserialized with their coordinates.")
	@ParameterizedTest
	@MethodSource("geoQueries")
	void deserializesGeoQuery(String json, GeoQueryVO expected) {
		assertEquals(expected, OBJECT_MAPPER.readValue(json, GeoQueryVO.class));
	}

	@DisplayName("GeoQueries survive a round trip.")
	@ParameterizedTest
	@MethodSource("geoQueries")
	void roundTripsGeoQuery(String json, GeoQueryVO expected) {
		String serialized = OBJECT_MAPPER.writeValueAsString(expected);
		assertEquals(expected, OBJECT_MAPPER.readValue(serialized, GeoQueryVO.class));
	}

	@DisplayName("Geometries are deserialized to their concrete VOs.")
	@ParameterizedTest
	@MethodSource("geometries")
	void deserializesGeometry(String json, GeometryVO expected) {
		GeometryVO geometry = OBJECT_MAPPER.readValue(json, GeometryVO.class);
		// the generated geometry VOs compare by identity, the coordinate VOs pin their concrete classes in equals
		assertEquals(expected.getClass(), geometry.getClass());
		assertEquals(coordinates(expected), coordinates(geometry));
	}

	@DisplayName("Coordinates without a supported shape are rejected.")
	@ParameterizedTest
	@ValueSource(strings = {
			"{\"a\":1}",
			"[{\"a\":1}]",
			"[\"a\"]",
			"[[[[[1,2]]]]]",
			"[[1,[2]]]",
			"[[]]",
			"[[[]]]",
			"[[[[1,2]],[]]]",
			"5",
			"\"8.68,49.4]\"",
			"\"[8.68,49.4] 1\"",
			"\"5\"",
			"\"{}\"",
			"\"\""
	})
	void rejectsInvalidCoordinates(String coordinates) {
		String json = "{\"geometry\":\"Point\",\"coordinates\":" + coordinates + "}";
		assertThrows(MismatchedInputException.class, () -> OBJECT_MAPPER.readValue(json, GeoQueryVO.class));
	}

	@DisplayName("Invalid String coordinates are rejected with the matching reason.")
	@ParameterizedTest
	@MethodSource("invalidStringCoordinates")
	void reportsInvalidStringCoordinates(String coordinates, String expectedReason) {
		MismatchedInputException exception = assertThrows(MismatchedInputException.class,
				() -> OBJECT_MAPPER.readValue(geoQuery(coordinates), GeoQueryVO.class));
		assertTrue(exception.getOriginalMessage().contains(expectedReason), exception.getOriginalMessage());
	}

	@DisplayName("Numeric coordinates are written as bare numbers.")
	@Test
	void writesNumericCoordinatesAsNumbers() {
		GeoQueryVO geoQuery = new GeoQueryVO().coordinates(numbers(8.68, 0));
		assertTrue(OBJECT_MAPPER.writeValueAsString(geoQuery).contains("\"coordinates\":[8.68,0]"));
	}

	@DisplayName("String coordinates are written back as an array.")
	@Test
	void writesStringCoordinatesAsArray() {
		GeoQueryVO geoQuery = OBJECT_MAPPER.readValue(geoQuery("\"" + POLYGON_ARRAY + "\""), GeoQueryVO.class);
		assertTrue(OBJECT_MAPPER.writeValueAsString(geoQuery).contains("\"coordinates\":[[[0.0,0.0],[0.0,1.0],[1.0,1.0],[0.0,0.0]]]"));
	}

	@DisplayName("Subscriptions with a geoQ survive a round trip.")
	@ParameterizedTest
	@MethodSource("geoQueries")
	void roundTripsSubscription(String json, GeoQueryVO geoQuery) {
		SubscriptionVO subscription = new SubscriptionVO()
				.id(SUBSCRIPTION_ID)
				.type(SubscriptionVO.Type.SUBSCRIPTION)
				.geoQ(geoQuery);
		String serialized = OBJECT_MAPPER.writeValueAsString(subscription);
		assertEquals(subscription, OBJECT_MAPPER.readValue(serialized, SubscriptionVO.class));
	}

	@DisplayName("The location of a ContextSourceRegistration is deserialized to its geometry VO.")
	@Test
	void deserializesRegistrationLocation() {
		String json = "{\"id\":\"urn:ngsi-ld:ContextSourceRegistration:geo\",\"type\":\"ContextSourceRegistration\","
				+ "\"information\":[],\"endpoint\":\"http://localhost:1026\","
				+ "\"location\":{\"type\":\"Point\",\"coordinates\":[1.0,2.0]}}";
		ContextSourceRegistrationVO registration = OBJECT_MAPPER.readValue(json, ContextSourceRegistrationVO.class);
		PointVO location = assertInstanceOf(PointVO.class, registration.getLocation());
		assertEquals(position(1, 2), location.getCoordinates());
	}

	private static Stream<Arguments> geoQueries() {
		GeoQueryVO point = new GeoQueryVO().georel(NEAR).geometry("Point").coordinates(numbers(8.68, 49.4));
		GeoQueryVO polygon = new GeoQueryVO().georel(WITHIN).geometry("Polygon")
				.coordinates(List.of(positions(position(0, 0), position(0, 1), position(1, 1), position(0, 0))));
		return Stream.of(
				Arguments.of(geoQuery(NEAR, "Point", POINT_ARRAY), point),
				Arguments.of(geoQuery(NEAR, "Point", "\"" + POINT_ARRAY + "\""), point),
				Arguments.of("{\"georel\":\"near;maxDistance==2000\",\"geometry\":\"Point\",\"coordinates\":[8,49],"
								+ "\"geoproperty\":\"" + GEOPROPERTY + "\"}",
						new GeoQueryVO().georel(NEAR).geometry("Point").coordinates(numbers(8, 49)).geoproperty(GEOPROPERTY)),
				Arguments.of(geoQuery(INTERSECTS, "LineString", "[[1,2],[3,4]]"),
						new GeoQueryVO().georel(INTERSECTS).geometry("LineString")
								.coordinates(List.of(position(1, 2), position(3, 4)))),
				Arguments.of(geoQuery(WITHIN, "Polygon", POLYGON_ARRAY), polygon),
				Arguments.of(geoQuery(WITHIN, "Polygon", "\"" + POLYGON_ARRAY + "\""), polygon),
				Arguments.of(geoQuery(WITHIN, "MultiPolygon", "[[[[0,0],[0,1],[1,1],[0,0]]],[[[2,2],[2,3],[3,3],[2,2]]]]"),
						new GeoQueryVO().georel(WITHIN).geometry("MultiPolygon").coordinates(List.of(
								polygon(ring(position(0, 0), position(0, 1), position(1, 1), position(0, 0))),
								polygon(ring(position(2, 2), position(2, 3), position(3, 3), position(2, 2)))))),
				Arguments.of(geoQuery(NEAR, "Point", "[]"), new GeoQueryVO().georel(NEAR).geometry("Point")),
				Arguments.of(geoQuery(NEAR, "Point", "\"[]\""), new GeoQueryVO().georel(NEAR).geometry("Point"))
		);
	}

	private static Stream<Arguments> invalidStringCoordinates() {
		return Stream.of(
				Arguments.of("\"8.68,49.4]\"", INVALID_JSON),
				Arguments.of("\"[8.68,49.4\"", INVALID_JSON),
				Arguments.of("\"[8.68,49.4] 1\"", TRAILING_CONTENT),
				Arguments.of("\"5\"", NOT_AN_ARRAY)
		);
	}

	private static Stream<Arguments> geometries() {
		LineStringDefinitionVO lineString = new LineStringDefinitionVO();
		lineString.addAll(List.of(position(1, 2), position(3, 4)));
		return Stream.of(
				Arguments.of("{\"type\":\"Point\",\"coordinates\":[1.0,2.0]}",
						new PointVO().coordinates(position(1, 2))),
				Arguments.of("{\"type\":\"MultiPoint\",\"coordinates\":[[1,2],[3,4]]}",
						new MultiPointVO().coordinates(positions(position(1, 2), position(3, 4)))),
				Arguments.of("{\"type\":\"LineString\",\"coordinates\":[[1,2],[3,4]]}",
						new LineStringVO().coordinates(lineString)),
				Arguments.of("{\"type\":\"MultiLineString\",\"coordinates\":[[[1,2],[3,4]]]}",
						new MultiLineStringVO().coordinates(List.of(lineString))),
				Arguments.of("{\"type\":\"Polygon\",\"coordinates\":" + POLYGON_ARRAY + "}",
						new PolygonVO().coordinates(polygon(ring(position(0, 0), position(0, 1), position(1, 1), position(0, 0))))),
				Arguments.of("{\"type\":\"MultiPolygon\",\"coordinates\":[" + POLYGON_ARRAY + "]}",
						new MultiPolygonVO().coordinates(List.of(
								polygon(ring(position(0, 0), position(0, 1), position(1, 1), position(0, 0))))))
		);
	}

	private static Object coordinates(GeometryVO geometry) {
		return switch (geometry) {
			case PointVO point -> point.getCoordinates();
			case MultiPointVO multiPoint -> multiPoint.getCoordinates();
			case LineStringVO lineString -> lineString.getCoordinates();
			case MultiLineStringVO multiLineString -> multiLineString.getCoordinates();
			case PolygonVO polygon -> polygon.getCoordinates();
			case MultiPolygonVO multiPolygon -> multiPolygon.getCoordinates();
			default -> throw new IllegalArgumentException("Unknown geometry " + geometry);
		};
	}

	private static String geoQuery(String coordinates) {
		return geoQuery(NEAR, "Point", coordinates);
	}

	private static String geoQuery(String georel, String geometry, String coordinates) {
		return "{\"georel\":\"" + georel + "\",\"geometry\":\"" + geometry + "\",\"coordinates\":" + coordinates + "}";
	}

	private static List<GeoQueryCoordinatesInnerVO> numbers(Number... values) {
		return Arrays.stream(values).<GeoQueryCoordinatesInnerVO>map(GeoQueryNumericCoordinate::new).toList();
	}

	private static PositionDefinitionVO position(double... values) {
		PositionDefinitionVO position = new PositionDefinitionVO();
		Arrays.stream(values).forEach(position::add);
		return position;
	}

	private static PositionArrayDefinitionVO positions(PositionDefinitionVO... positions) {
		PositionArrayDefinitionVO positionArray = new PositionArrayDefinitionVO();
		positionArray.addAll(List.of(positions));
		return positionArray;
	}

	private static LinearRingDefinitionVO ring(PositionDefinitionVO... positions) {
		LinearRingDefinitionVO ring = new LinearRingDefinitionVO();
		ring.addAll(List.of(positions));
		return ring;
	}

	private static PolygonDefinitionVO polygon(LinearRingDefinitionVO... rings) {
		PolygonDefinitionVO polygon = new PolygonDefinitionVO();
		polygon.addAll(List.of(rings));
		return polygon;
	}
}
