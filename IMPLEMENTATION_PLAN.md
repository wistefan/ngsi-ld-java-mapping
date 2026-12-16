# Implementation Plan: [MAPPING] SubscriptionVO cannot be deserialized: PositionDefinitionVO and PositionArrayDefinitionVO are deduction-ambiguous

## Overview
`CoordinatesVO` and `GeoQueryCoordinatesInnerVO` use `@JsonTypeInfo(use = DEDUCTION)` over `PositionDefinitionVO`, `PositionArrayDefinitionVO`, `LineStringDefinitionVO` and `PolygonDefinitionVO`. All four are `ArrayList` subclasses with the same signature. The concrete classes inherit the type info from the interface, so Jackson fails while it builds the deserializer for any of them. This affects `SubscriptionVO.geoQ` (`GeoQueryVO`), `QueryVO`, `SubscriptionFragmentVO`, every GeoJSON geometry VO (`PointVO`, `PolygonVO`, `MultiPolygonVO`, `MultiPointVO`, `LineStringVO`, `MultiLineStringVO`) and therefore `ContextSourceRegistrationVO`/`ContextSourceRegistrationFragmentVO.location` (`GeometryVO`).

We fix the root cause once, in a shared Jackson module:
- A mixin with `@JsonTypeInfo(use = NONE)` on `CoordinatesVO` and on `GeoQueryCoordinatesInnerVO`. The concrete `ArrayList` subclasses then deserialize natively, and every geometry VO works.
- A shape-based deserializer for the abstract `GeoQueryCoordinatesInnerVO` (number vs. array depth), the only place where the concrete type cannot be read from the declared property type.

The module is used by both `NgsiLdMappingModule` and `CacheSerdeableObjectMapper` (which backs `EntityVOSerializer`/Redis and has no geo handling today). The lossy `GeoQueryDeserializer` stub goes away, because `GeoQueryVO` then deserializes as a plain bean. A round-trip test over the top-level model types, including `ContextSourceRegistrationVO` with a `location`, locks this in. Generated code (`target/generated-sources/openapi`) and `api/broker-client.yaml` stay unchanged.

Out of scope: a plain `JsonMapper.builder().build()` without the library's module stays broken. It could be fixed by changing `api/broker-client.yaml`, but that changes the public generated VO types (and their Jackson annotations) that consumers compile against, which is a breaking change. The acceptance bar is that the library's own mappers round-trip.

## Background (facts verified against the generated sources)
- `GeoQueryVO`: `String georel`, `List<GeoQueryCoordinatesInnerVO> coordinates` (defaults to an empty `ArrayList`), `String geometry`, `String geoproperty` (`NON_NULL`). It has generated `equals`/`hashCode`.
- `GeoQueryCoordinatesInnerVO` (spec: items `oneOf[integer, coordinates]`) is a DEDUCTION interface whose only subtype is `CoordinatesVO`. No generated type can hold the numeric branch.
- `CoordinatesVO` (DEDUCTION, extends `GeoQueryCoordinatesInnerVO`) is implemented by:
  - `PositionDefinitionVO extends ArrayList<Double>`
  - `PositionArrayDefinitionVO extends ArrayList<PositionDefinitionVO>`
  - `LineStringDefinitionVO extends ArrayList<PositionDefinitionVO>`
  - `PolygonDefinitionVO extends ArrayList<LinearRingDefinitionVO>`, where `LinearRingDefinitionVO extends ArrayList<PositionDefinitionVO>` is not a `CoordinatesVO`.
- The geometry VOs declare concrete coordinate types (`PointVO.coordinates` is `PositionDefinitionVO`, `PolygonVO.coordinates` is `PolygonDefinitionVO`, `MultiPolygonVO.coordinates` is `List<PolygonDefinitionVO>`, ...). `GeometryVO` is NAME-typed on `type` over them. Once the DEDUCTION is neutralised they need nothing else (verified by the reviewer's probe: `{"type":"Point","coordinates":[1.0,2.0]}` reads as `PointVO` holding a `PositionDefinitionVO`, and a Polygon as `PolygonDefinitionVO` of `LinearRingDefinitionVO`).
- `GeoPropertyVO.value` is an untyped `Object`, so `EntityVO` locations are not affected.
- The generated list VOs compare with `getClass()` in `equals`, so a round trip has to produce the same concrete class.
- `NgsiLdMappingModule` registers `AdditionalPropertyMixin` and `GeoQueryDeserializer`. `CacheSerdeableObjectMapper` registers different discriminator mixins for `AdditionalProperty*VO`. Do **not** add the whole `NgsiLdMappingModule` to it, because its `AdditionalPropertyMixin` would compete with the cache mixins.
- On `main` the module mapper already reads `{"id":...}` as `SubscriptionVO` (the stub hides the problem by dropping `geoQ`). Only the cache mapper fails on it. Acceptance criteria therefore have to exercise real coordinates.

## Steps

### Step 1: Shared coordinates module (mixins + GeoQueryCoordinatesInnerVO deserializer)
New files in `src/main/java/io/github/wistefan/mapping/` (tabs, like `NgsiLdMappingModule`):

- `mixins/NoTypeInfoMixin.java`: an empty interface annotated `@JsonTypeInfo(use = JsonTypeInfo.Id.NONE)`, one-line Javadoc (switches off the generated, ambiguous DEDUCTION type info).
- `GeoQueryNumericCoordinate.java`: `record GeoQueryNumericCoordinate(Number value) implements GeoQueryCoordinatesInnerVO`, `@JsonValue` (`com.fasterxml.jackson.annotation`) on the accessor so it serializes as a bare number. Keep the `Number` from the tree (`numberValue()`) so `0` stays an int in the JSON. One-line Javadoc. (Verified by the reviewer on both mappers: it writes `"coordinates":[8.68,0]`.)
- `GeoQueryCoordinateDeserializer.java`: `StdDeserializer<GeoQueryCoordinatesInnerVO>`. Reads the element as a tree and picks the type by shape:
  - number → `GeoQueryNumericCoordinate` (Point queries, e.g. `[8.68, 49.4]`)
  - array of numbers → `PositionDefinitionVO` (elements of LineString/MultiPoint queries)
  - array of arrays of numbers → `PositionArrayDefinitionVO` (rings of a Polygon). The type is chosen on purpose: `LineStringDefinitionVO` has the same JSON shape and is never produced. Say so in a one-line comment.
  - array of arrays of arrays of numbers → `PolygonDefinitionVO` (MultiPolygon)
  - anything else (string, object, deeper nesting, mixed depths) → `ctxt.reportInputMismatch(...)`.
  - Once the shape is known, convert with `ctxt.readTreeAsValue(node, <ConcreteVO>.class)`. That is safe because of the mixin. Define the nesting depths as named constants.
- `CoordinatesModule.java` (name may differ): the single place that sets the `NoTypeInfoMixin` for `CoordinatesVO` and `GeoQueryCoordinatesInnerVO` and adds `GeoQueryCoordinatesInnerVO.class → new GeoQueryCoordinateDeserializer()`. Expose the registration as a static helper (e.g. `static void register(SimpleModule module)`) so `NgsiLdMappingModule` can apply it to itself. The class itself is a `SimpleModule` for `CacheSerdeableObjectMapper` (Step 2). Short class Javadoc saying why it exists (generated coordinate types are deduction-ambiguous).

Changes to existing code:
- `NgsiLdMappingModule`: apply the coordinates registration. Remove the `GeoQueryDeserializer` registration. Keep the same `MODULE_NAME` and the `AdditionalPropertyMixin`, so `EntityVOMapper`'s fail-fast check keeps working.
- Delete `GeoQueryDeserializer.java` and `src/test/java/io/github/wistefan/mapping/desc/GeoQueryDeserializerTest.java`. `GeoQueryVO` is a plain bean now. Keeping a public stub that silently drops data would be a trap. This removes a public class: see "Decisions for review".
- `MappingContextTest.deserializesGeoQuery` asserts the empty result of the stub. Change it to assert that `GEO_QUERY` reads back with its coordinates.
- `AGENTS.md`: replace the `GeoQueryDeserializer.java` line with the new files (coordinates module + `GeoQueryCoordinatesInnerVO` deserializer + numeric coordinate).

Tests: new `src/test/java/io/github/wistefan/mapping/desc/CoordinatesModuleTest.java`, using a `JsonMapper` with `NgsiLdMappingModule`:
- `@ParameterizedTest` + `@MethodSource`, JSON → expected `GeoQueryVO`: Point (with `georel` `near;maxDistance==2000`), LineString, Polygon, MultiPolygon, with and without `geoproperty`, and empty `coordinates`. Assert `equals`, which also pins the concrete VO classes.
- Parameterized JSON → expected `GeometryVO`: one case per geometry type (`PointVO`, `MultiPointVO`, `LineStringVO`, `MultiLineStringVO`, `PolygonVO`, `MultiPolygonVO`).
- Parameterized failure cases for `GeoQueryVO` (string `coordinates`, object element, 4-deep nesting, mixed depths) asserting `MismatchedInputException`/`DatabindException`.
- Parameterized round trip `GeoQueryVO` → JSON → `GeoQueryVO` for each geometry, and a check that a numeric coordinate is written as a bare number.

Acceptance: `mvn clean verify` is green. On a mapper with `NgsiLdMappingModule`, a `SubscriptionVO` whose `geoQ` holds Point coordinates, and one with Polygon coordinates, read back `equals` to the original. A `ContextSourceRegistrationVO` with a Point `location` reads back as `PointVO`.

### Step 2: Register the coordinates module on CacheSerdeableObjectMapper
In `src/main/java/io/github/wistefan/mapping/CacheSerdeableObjectMapper.java` (4-space indent), add `new CoordinatesModule()` to the builder before `findAndAddModules()`. Don't add `AdditionalPropertyMixin` or `NgsiLdMappingModule`.

Tests: in `src/test/java/io/github/wistefan/mapping/desc/EntityVOSerializerTest.java`, add a parameterized test that reproduces the ticket. Through `EntityVOSerializer` with `new CacheSerdeableObjectMapper()`, serialize and deserialize:
- a `SubscriptionVO` with only an `id`;
- one with `geoQ` (Point) plus `entities`, `notification` (`NotificationParamsVO` with an endpoint URI) and `q`;
- a `ContextSourceRegistrationVO` with a Polygon `location`.

Assert equality with the original.

Acceptance: the reproduction from the ticket (`serializer.deserialize(bytes, SubscriptionVO.class)`) no longer throws, the new cases pass, and the existing `EntityVOSerializerTest` cases still pass.

### Step 3: Round-trip regression test over the top-level model types
Add `src/test/java/io/github/wistefan/mapping/desc/ModelRoundTripTest.java`, a single `@ParameterizedTest` with `@MethodSource` over the cross product of:
- **mappers:** `EntityVOSerializer(new CacheSerdeableObjectMapper())` and a hand-built `JsonMapper.builder().addModule(new NgsiLdMappingModule()).build()`. Hide them behind a small round-trip function so both share one assertion path.
- **values:**
  - `EntityVO`: bare; with a `PropertyVO`, a `RelationshipVO` and a `GeoPropertyVO` (location)
  - `SubscriptionVO`: bare (id only); with `geoQ` Point; with `geoQ` Polygon; fully populated (entities, watchedAttributes, q, notification)
  - `NotificationParamsVO`: with endpoint
  - `NotificationVO`: with one `EntityVO` in `data`
  - `ContextSourceRegistrationVO`: with a Point `location`; with a MultiPolygon `location`

Each case serializes, deserializes to the same class and asserts `assertEquals(original, readBack)`. Where generated `equals` is too strict for a mapper (e.g. instant precision or additional-property handling on the hand-built mapper), compare the re-serialized JSON instead, and say why in a one-line comment. Don't drop the case. Use named constants for the URNs/ids.

If a case exposes another non-deserializable type, fix it in this step only if the fix is small and in the same spirit (module-level deserializer/mixin). Otherwise mark the case `@Disabled` with a reason and record it in the completion comment as a follow-up.

Acceptance: `mvn clean test` is green. The new test fails on `main` for the `SubscriptionVO` geo cases on both mappers, and for the `ContextSourceRegistrationVO` cases (check by reasoning or by stashing the Step 1/2 changes).

## Decisions for review
- A malformed `geoQ` now fails instead of being silently dropped.
- LineString-shaped geo-query elements always come back as `PositionArrayDefinitionVO`.
- `GeoQueryDeserializer` (a public class) is deleted. Consumers that referenced it directly would break, so the merge needs the matching semver label.
- A plain `JsonMapper` without the module is out of scope (see Overview).
