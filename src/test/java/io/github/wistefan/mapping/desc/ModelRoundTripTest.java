package io.github.wistefan.mapping.desc;

import io.github.wistefan.mapping.CacheSerdeableObjectMapper;
import io.github.wistefan.mapping.EntityVOSerializer;
import io.github.wistefan.mapping.GeoQueryNumericCoordinate;
import io.github.wistefan.mapping.NgsiLdMappingModule;
import org.fiware.ngsi.model.ContextSourceRegistrationVO;
import org.fiware.ngsi.model.EndpointVO;
import org.fiware.ngsi.model.EntityInfoVO;
import org.fiware.ngsi.model.EntityVO;
import org.fiware.ngsi.model.GeoPropertyVO;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import org.fiware.ngsi.model.GeoQueryVO;
import org.fiware.ngsi.model.GeometryVO;
import org.fiware.ngsi.model.LinearRingDefinitionVO;
import org.fiware.ngsi.model.MultiPolygonVO;
import org.fiware.ngsi.model.NotificationParamsVO;
import org.fiware.ngsi.model.NotificationVO;
import org.fiware.ngsi.model.PointVO;
import org.fiware.ngsi.model.PolygonDefinitionVO;
import org.fiware.ngsi.model.PositionArrayDefinitionVO;
import org.fiware.ngsi.model.PositionDefinitionVO;
import org.fiware.ngsi.model.PropertyVO;
import org.fiware.ngsi.model.RegistrationInfoVO;
import org.fiware.ngsi.model.RelationshipVO;
import org.fiware.ngsi.model.SubscriptionVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Round-trips the top-level NGSI-LD model types through every mapper the library ships.
 */
class ModelRoundTripTest {

	private static final URI ENTITY_ID = URI.create("urn:ngsi-ld:Building:round-trip");
	private static final URI RELATED_ENTITY_ID = URI.create("urn:ngsi-ld:Owner:round-trip");
	private static final URI SUBSCRIPTION_ID = URI.create("urn:ngsi-ld:Subscription:round-trip");
	private static final URI NOTIFICATION_ID = URI.create("urn:ngsi-ld:Notification:round-trip");
	private static final URI REGISTRATION_ID = URI.create("urn:ngsi-ld:ContextSourceRegistration:round-trip");
	private static final URI NOTIFICATION_ENDPOINT = URI.create("http://notification.example.org/notify");
	private static final URI CONTEXT_SOURCE_ENDPOINT = URI.create("http://context-source.example.org");
	private static final String ENTITY_TYPE = "Building";
	private static final String NOTIFICATION_TYPE = "Notification";
	private static final String PROPERTY_NAME = "height";
	private static final String RELATIONSHIP_NAME = "owner";
	private static final double PROPERTY_VALUE = 12.5;
	private static final String UNIT_CODE = "MTR";
	private static final String QUERY = "height>10";
	private static final String NEAR = "near;maxDistance==2000";
	private static final String WITHIN = "within";
	private static final String POINT = "Point";
	private static final String POLYGON = "Polygon";
	private static final String NOTIFICATION_FORMAT = "normalized";
	private static final Instant NOTIFIED_AT = Instant.parse("2026-01-01T12:00:00Z");
	private static final double LONGITUDE = 8.68;
	private static final double LATITUDE = 49.4;

	private static final ObjectMapper TREE_MAPPER = JsonMapper.builder().build();

	@DisplayName("Top-level model types survive a round trip through the library's mappers.")
	@ParameterizedTest(name = "{0}: {1}")
	@MethodSource("mappersAndModels")
	void roundTripsModel(ModelMapper mapper, String description, Object model, Comparison comparison) {
		byte[] serialized = mapper.writer().apply(model);
		Object readBack = assertInstanceOf(model.getClass(), mapper.reader().apply(serialized, model.getClass()));

		switch (comparison) {
			case EQUALS -> assertEquals(model, readBack);
			// nested generated VOs (attributes, geometries) inherit Object#equals, so the JSON is compared instead
			case JSON -> assertEquals(TREE_MAPPER.readTree(serialized),
					TREE_MAPPER.readTree(mapper.writer().apply(readBack)));
		}
	}

	private static Stream<Arguments> mappersAndModels() {
		return mappers().flatMap(mapper -> models().map(model -> {
			Object[] modelArguments = model.get();
			return Arguments.of(mapper, modelArguments[0], modelArguments[1], modelArguments[2]);
		}));
	}

	private static Stream<ModelMapper> mappers() {
		EntityVOSerializer serializer = new EntityVOSerializer(new CacheSerdeableObjectMapper());
		ObjectMapper moduleMapper = JsonMapper.builder().addModule(new NgsiLdMappingModule()).build();
		return Stream.of(
				new ModelMapper("EntityVOSerializer",
						model -> serializer.serialize(model).orElseThrow(),
						(json, type) -> serializer.deserialize(json, type).orElseThrow()),
				new ModelMapper("NgsiLdMappingModule",
						moduleMapper::writeValueAsBytes,
						moduleMapper::readValue));
	}

	private static Stream<Arguments> models() {
		return Stream.of(
				Arguments.of("bare entity", new EntityVO().id(ENTITY_ID).type(ENTITY_TYPE), Comparison.EQUALS),
				Arguments.of("entity with attributes", entityWithAttributes(), Comparison.JSON),
				Arguments.of("bare subscription", new SubscriptionVO().id(SUBSCRIPTION_ID), Comparison.EQUALS),
				Arguments.of("subscription with Point geoQ", subscription(pointGeoQuery()), Comparison.EQUALS),
				Arguments.of("subscription with Polygon geoQ", subscription(polygonGeoQuery()), Comparison.EQUALS),
				Arguments.of("fully populated subscription", fullSubscription(), Comparison.EQUALS),
				Arguments.of("notification params", notificationParams(), Comparison.EQUALS),
				Arguments.of("notification", notification(), Comparison.EQUALS),
				Arguments.of("registration with Point location", registration(pointLocation()), Comparison.JSON),
				Arguments.of("registration with MultiPolygon location", registration(multiPolygonLocation()),
						Comparison.JSON));
	}

	private static EntityVO entityWithAttributes() {
		GeoPropertyVO location = new GeoPropertyVO();
		location.setValue(Map.of("type", POINT, "coordinates", List.of(LONGITUDE, LATITUDE)));

		PropertyVO property = new PropertyVO();
		property.setValue(PROPERTY_VALUE);
		property.setUnitCode(UNIT_CODE);

		RelationshipVO relationship = new RelationshipVO();
		relationship.setObject(RELATED_ENTITY_ID);

		EntityVO entity = new EntityVO().id(ENTITY_ID).type(ENTITY_TYPE).location(location);
		entity.setAdditionalProperties(PROPERTY_NAME, property);
		entity.setAdditionalProperties(RELATIONSHIP_NAME, relationship);
		return entity;
	}

	private static GeoQueryVO pointGeoQuery() {
		return new GeoQueryVO().georel(NEAR).geometry(POINT).coordinates(new ArrayList<>(List.<GeoQueryCoordinatesInnerVO>of(
				new GeoQueryNumericCoordinate(LONGITUDE), new GeoQueryNumericCoordinate(LATITUDE))));
	}

	private static GeoQueryVO polygonGeoQuery() {
		PositionArrayDefinitionVO ring = new PositionArrayDefinitionVO();
		ring.addAll(List.of(position(0, 0), position(0, 1), position(1, 1), position(0, 0)));
		return new GeoQueryVO().georel(WITHIN).geometry(POLYGON)
				.coordinates(new ArrayList<>(List.<GeoQueryCoordinatesInnerVO>of(ring)));
	}

	private static SubscriptionVO subscription(GeoQueryVO geoQuery) {
		SubscriptionVO subscription = new SubscriptionVO().id(SUBSCRIPTION_ID);
		subscription.setGeoQ(geoQuery);
		return subscription;
	}

	private static SubscriptionVO fullSubscription() {
		SubscriptionVO subscription = new SubscriptionVO()
				.id(SUBSCRIPTION_ID)
				.type(SubscriptionVO.Type.SUBSCRIPTION)
				.entities(List.of(new EntityInfoVO().id(ENTITY_ID.toString()).type(ENTITY_TYPE)));
		subscription.setWatchedAttributes(Set.of(PROPERTY_NAME));
		subscription.setQ(QUERY);
		subscription.setNotification(notificationParams());
		return subscription;
	}

	private static NotificationParamsVO notificationParams() {
		NotificationParamsVO notificationParams = new NotificationParamsVO();
		notificationParams.setEndpoint(new EndpointVO().uri(NOTIFICATION_ENDPOINT));
		notificationParams.setAttributes(Set.of(PROPERTY_NAME));
		notificationParams.setFormat(NOTIFICATION_FORMAT);
		return notificationParams;
	}

	private static NotificationVO notification() {
		NotificationVO notification = new NotificationVO()
				.id(NOTIFICATION_ID)
				.type(NOTIFICATION_TYPE)
				.subscriptionId(SUBSCRIPTION_ID);
		notification.setNotifiedAt(NOTIFIED_AT);
		notification.setData(new ArrayList<>(List.of(new EntityVO().id(ENTITY_ID).type(ENTITY_TYPE))));
		return notification;
	}

	private static ContextSourceRegistrationVO registration(GeometryVO location) {
		return new ContextSourceRegistrationVO()
				.id(REGISTRATION_ID)
				.type(ContextSourceRegistrationVO.Type.CONTEXTSOURCEREGISTRATION)
				.information(List.of(new RegistrationInfoVO().entities(List.of(new EntityInfoVO().type(ENTITY_TYPE)))))
				.endpoint(CONTEXT_SOURCE_ENDPOINT)
				.location(location);
	}

	private static PointVO pointLocation() {
		PointVO point = new PointVO();
		point.setCoordinates(position(LONGITUDE, LATITUDE));
		return point;
	}

	private static MultiPolygonVO multiPolygonLocation() {
		MultiPolygonVO multiPolygon = new MultiPolygonVO();
		multiPolygon.setCoordinates(List.of(
				polygon(ring(position(0, 0), position(0, 1), position(1, 1), position(0, 0))),
				polygon(ring(position(2, 2), position(2, 3), position(3, 3), position(2, 2)))));
		return multiPolygon;
	}

	private static PositionDefinitionVO position(double... values) {
		PositionDefinitionVO position = new PositionDefinitionVO();
		Arrays.stream(values).forEach(position::add);
		return position;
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

	private enum Comparison { EQUALS, JSON }

	private record ModelMapper(String name, Function<Object, byte[]> writer,
							   BiFunction<byte[], Class<?>, Object> reader) {
		@Override
		public String toString() {
			return name;
		}
	}
}
