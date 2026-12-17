package io.github.wistefan.mapping.desc;

import io.github.wistefan.mapping.CacheSerdeableObjectMapper;
import io.github.wistefan.mapping.EntityVOSerializer;
import io.github.wistefan.mapping.GeoQueryNumericCoordinate;
import io.github.wistefan.mapping.desc.pojos.MySimplePojo;
import io.micronaut.core.type.Argument;
import org.fiware.ngsi.model.ContextSourceRegistrationVO;
import org.fiware.ngsi.model.EndpointVO;
import org.fiware.ngsi.model.EntityInfoVO;
import org.fiware.ngsi.model.EntityVO;
import org.fiware.ngsi.model.GeoPropertyVO;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import org.fiware.ngsi.model.GeoQueryVO;
import org.fiware.ngsi.model.LinearRingDefinitionVO;
import org.fiware.ngsi.model.NotificationParamsVO;
import org.fiware.ngsi.model.PolygonDefinitionVO;
import org.fiware.ngsi.model.PolygonVO;
import org.fiware.ngsi.model.PositionDefinitionVO;
import org.fiware.ngsi.model.RegistrationInfoVO;
import org.fiware.ngsi.model.SubscriptionVO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public class EntityVOSerializerTest {

    private EntityVOSerializer entityVOSerializer;
    private static final CacheSerdeableObjectMapper objectMapper = new CacheSerdeableObjectMapper();

    private static final URI SUBSCRIPTION_ID = URI.create("urn:ngsi-ld:Subscription:test");
    private static final URI REGISTRATION_ID = URI.create("urn:ngsi-ld:ContextSourceRegistration:test");
    private static final URI NOTIFICATION_ENDPOINT = URI.create("http://notification.example.org/notify");
    private static final URI CONTEXT_SOURCE_ENDPOINT = URI.create("http://context-source.example.org");
    private static final URI ENTITY_ID = URI.create("urn:ngsi-ld:Building:test");
    private static final String ENTITY_TYPE = "Building";
    private static final String QUERY = "height>10";
    private static final String GEO_REL = "near;maxDistance==2000";
    private static final String POINT = "Point";

    @BeforeEach
    public void setup() {
        entityVOSerializer = new EntityVOSerializer(objectMapper);
    }

    @Test
    public void testPolymorphicFields() {
        EntityVO entityVO = new EntityVO();
        entityVO.setCreatedAt(Instant.now());
        GeoPropertyVO location = new GeoPropertyVO();
        location.setUnitCode("AA");
        location.setValue("val");
        entityVO.setLocation(location);
        entityVO.setAdditionalProperties("dd", location);

        Optional<byte[]> s1 = entityVOSerializer.serialize(entityVO);
        Assertions.assertTrue(s1.isPresent());

        Optional<EntityVO> d1 = entityVOSerializer.deserialize(s1.get(), EntityVO.class);
        Assertions.assertTrue(d1.isPresent());
        Assertions.assertEquals(entityVO.getLocation().getType(), d1.get().getLocation().getType());

        Optional<byte[]> s2 = entityVOSerializer.serialize(List.of(entityVO));
        Assertions.assertTrue(s2.isPresent());

        Optional<?> d2 = entityVOSerializer.deserialize(s2.get(), Argument.of(List.class, EntityVO.class));
        Assertions.assertTrue(d2.isPresent());
    }

    @Test
    public void testListFields() {
        MySimplePojo pojo = new MySimplePojo();
        pojo.setNumbers(List.of(1,2,3));

        Optional<byte[]> s1 = entityVOSerializer.serialize(pojo);
        Assertions.assertTrue(s1.isPresent());

        Optional<MySimplePojo> d1 = entityVOSerializer.deserialize(s1.get(), MySimplePojo.class);
        Assertions.assertTrue(d1.isPresent());
        Assertions.assertEquals(pojo, d1.get());
    }

    @Test
    public void testListObjects() {
        MySimplePojo pojo = new MySimplePojo();
        pojo.setNumbers(List.of(1,2,3));
        pojo.setMyName("Name");

        Optional<byte[]> s1 = entityVOSerializer.serialize(List.of(pojo));
        Assertions.assertTrue(s1.isPresent());

        Optional<?> d1 = entityVOSerializer.deserialize(s1.get(), Argument.of(List.class, MySimplePojo.class));
        Assertions.assertTrue(d1.isPresent());
        Assertions.assertEquals(List.of(pojo), d1.get());
    }

    @ParameterizedTest
    @MethodSource("subscriptions")
    public void testSubscriptionRoundTrip(SubscriptionVO subscription) {
        Assertions.assertEquals(subscription, roundTrip(subscription));
    }

    @Test
    public void testRegistrationWithPolygonLocationRoundTrip() {
        ContextSourceRegistrationVO registration = polygonRegistration();
        ContextSourceRegistrationVO readBack = roundTrip(registration);

        // generated geometry VOs inherit Object#equals, so the location is compared by its coordinates
        PolygonVO location = Assertions.assertInstanceOf(PolygonVO.class, readBack.getLocation());
        Assertions.assertEquals(((PolygonVO) registration.getLocation()).getCoordinates(), location.getCoordinates());

        // drop the already-checked locations so the remaining fields can be compared with equals
        registration.setLocation(null);
        readBack.setLocation(null);
        Assertions.assertEquals(registration, readBack);
    }

    @SuppressWarnings("unchecked")
    private <T> T roundTrip(T model) {
        byte[] serialized = entityVOSerializer.serialize(model).orElseThrow();
        return entityVOSerializer.deserialize(serialized, (Class<T>) model.getClass()).orElseThrow();
    }

    private static Stream<Arguments> subscriptions() {
        return Stream.of(
                Arguments.of(new SubscriptionVO().id(SUBSCRIPTION_ID)),
                Arguments.of(geoSubscription()));
    }

    private static SubscriptionVO geoSubscription() {
        GeoQueryVO geoQuery = new GeoQueryVO();
        geoQuery.setGeorel(GEO_REL);
        geoQuery.setGeometry(POINT);
        geoQuery.setCoordinates(new ArrayList<>(List.<GeoQueryCoordinatesInnerVO>of(
                new GeoQueryNumericCoordinate(8.68), new GeoQueryNumericCoordinate(49.4))));

        NotificationParamsVO notification = new NotificationParamsVO();
        notification.setEndpoint(new EndpointVO().uri(NOTIFICATION_ENDPOINT));

        SubscriptionVO subscription = new SubscriptionVO()
                .id(SUBSCRIPTION_ID)
                .type(SubscriptionVO.Type.SUBSCRIPTION)
                .entities(List.of(new EntityInfoVO().id(ENTITY_ID.toString()).type(ENTITY_TYPE)));
        subscription.setGeoQ(geoQuery);
        subscription.setNotification(notification);
        subscription.setQ(QUERY);
        return subscription;
    }

    private static ContextSourceRegistrationVO polygonRegistration() {
        PolygonVO polygon = new PolygonVO();
        polygon.setCoordinates(polygon(ring(
                position(8.0, 49.0), position(9.0, 49.0), position(9.0, 50.0), position(8.0, 49.0))));
        return new ContextSourceRegistrationVO()
                .id(REGISTRATION_ID)
                .type(ContextSourceRegistrationVO.Type.CONTEXTSOURCEREGISTRATION)
                .information(List.of(new RegistrationInfoVO()
                        .entities(List.of(new EntityInfoVO().type(ENTITY_TYPE)))))
                .endpoint(CONTEXT_SOURCE_ENDPOINT)
                .location(polygon);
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
}
