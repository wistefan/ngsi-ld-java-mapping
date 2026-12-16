# Implementation Plan: [MAPPING] SubscriptionVO cannot be deserialized: PositionDefinitionVO and PositionArrayDefinitionVO are deduction-ambiguous

## Overview
`SubscriptionVO.geoQ` (`GeoQueryVO`) has `List<GeoQueryCoordinatesInnerVO> coordinates`. Both that interface and `CoordinatesVO` use `@JsonTypeInfo(use = DEDUCTION)` over `PositionDefinitionVO`, `PositionArrayDefinitionVO`, `LineStringDefinitionVO` and `PolygonDefinitionVO`. All four are `ArrayList` subclasses with the same signature, so Jackson fails while it builds the deserializer. We will replace the lossy `GeoQueryDeserializer` stub with one that picks the type from the shape of `coordinates`. We will then register it on `CacheSerdeableObjectMapper`, which backs `EntityVOSerializer`/Redis and has no geo-query handling today. A round-trip test over the top-level model types locks this in. Generated code (`target/generated-sources/openapi`) and `api/broker-client.yaml` stay unchanged.

Out of scope: a plain `JsonMapper.builder().build()` without the library's module stays broken, because that cannot be fixed without changing generated code. The acceptance bar is that the library's own mappers round-trip.

## Background (facts verified against the generated sources)
- `GeoQueryVO`: `String georel`, `List<GeoQueryCoordinatesInnerVO> coordinates` (defaults to an empty `ArrayList`), `String geometry`, `String geoproperty` (`NON_NULL`). It has generated `equals`/`hashCode`.
- `GeoQueryCoordinatesInnerVO` (spec: items `oneOf[integer, coordinates]`) is a DEDUCTION interface whose only subtype is `CoordinatesVO`. No generated type can hold the numeric branch.
- `CoordinatesVO` (DEDUCTION) is implemented by:
  - `PositionDefinitionVO extends ArrayList<Double>`
  - `PositionArrayDefinitionVO extends ArrayList<PositionDefinitionVO>`
  - `LineStringDefinitionVO extends ArrayList<PositionDefinitionVO>`
  - `PolygonDefinitionVO extends ArrayList<LinearRingDefinitionVO>`, where `LinearRingDefinitionVO extends ArrayList<PositionDefinitionVO>` is not a `CoordinatesVO`.
- The generated list VOs compare with `getClass()` in `equals`, so a round trip has to produce the same concrete class.
- `NgsiLdMappingModule` registers `AdditionalPropertyMixin` and `GeoQueryDeserializer`. `CacheSerdeableObjectMapper` registers different discriminator mixins for `AdditionalProperty*VO`. Do **not** add the whole `NgsiLdMappingModule` to it, because its `AdditionalPropertyMixin` would compete with the cache mixins.

## Steps

### Step 1: Shape-based GeoQueryVO deserializer
Replace the stub in `src/main/java/io/github/wistefan/mapping/GeoQueryDeserializer.java` (4-space indent, keep `StdDeserializer<GeoQueryVO>`) with a real deserializer. It reads the value as a tree (`p.readValueAsTree()` / `ctxt.readTree(p)`).

- Copy `georel`, `geometry` and `geoproperty` as text when present. Ignore unknown fields, matching the current tolerance.
- `coordinates` must be a JSON array when present. Map each element by shape:
  - number → new library type `GeoQueryNumericCoordinate` (see below). This covers Point, e.g. `[8.68, 49.4]`.
  - array of numbers → `PositionDefinitionVO` (elements of LineString/MultiPoint queries)
  - array of arrays of numbers → `PositionArrayDefinitionVO` (rings of a Polygon). The type is chosen on purpose: `LineStringDefinitionVO` has the same JSON shape and is never produced. Say so in a one-line comment.
  - array of arrays of arrays of numbers → `PolygonDefinitionVO` with `LinearRingDefinitionVO` rings (MultiPolygon)
  - anything else (string, object, deeper nesting, mixed depths) → `ctxt.reportInputMismatch(...)`. Deliberate change from the stub: fail loudly instead of silently dropping `geoQ`.
- Define the nesting depths as named constants, not magic numbers.
- A non-object `GeoQueryVO` value (e.g. a bare string) → `reportInputMismatch`. JSON `null` keeps Jackson's normal handling.
- Build the VO lists by hand from the tree (`node.doubleValue()` for positions). Never delegate to Jackson for any `CoordinatesVO`/`GeoQueryCoordinatesInnerVO` type, because building those deserializers throws.

New file `src/main/java/io/github/wistefan/mapping/GeoQueryNumericCoordinate.java`: a `record GeoQueryNumericCoordinate(Number value) implements GeoQueryCoordinatesInnerVO`, with `@JsonValue` (`com.fasterxml.jackson.annotation`) on the accessor so it serializes as a bare number. Keep the `Number` from the tree (`numberValue()`) so `0` stays an int in the JSON. Give it a one-line Javadoc. Check that serializing a `GeoQueryVO` that holds it writes plain numbers through the DEDUCTION type serializer. If it does not, add the smallest fix in the module, e.g. a serializer for `GeoQueryNumericCoordinate`.

Update the class Javadoc of `GeoQueryDeserializer` to one or two lines (why it exists: the generated coordinate types are deduction-ambiguous). Update the `GeoQueryDeserializer.java` line in `AGENTS.md` ("returns empty GeoQueryVO" → "shape-based coordinates deserializer").

Tests: rewrite `src/test/java/io/github/wistefan/mapping/desc/GeoQueryDeserializerTest.java` (it currently asserts an empty result).
- `@ParameterizedTest` + `@MethodSource` with JSON → expected `GeoQueryVO` cases: Point (with `georel` `near;maxDistance==2000`), LineString, Polygon, MultiPolygon, with and without `geoproperty`, unknown extra field ignored, and empty `coordinates`.
- Parameterized failure cases (string `coordinates`, object element, 4-deep nesting, bare string value) asserting `MismatchedInputException` / `DatabindException`.
- Parameterized round trip `GeoQueryVO` → JSON → `GeoQueryVO` for each geometry, using the existing `JsonMapper` with `NgsiLdMappingModule`.

Acceptance: `mvn clean verify` is green, and `mapper.readValue("{\"id\":\"urn:ngsi-ld:Subscription:probe\"}", SubscriptionVO.class)` works on a mapper with `NgsiLdMappingModule`.

### Step 2: Register the geo-query deserializer on CacheSerdeableObjectMapper
In `src/main/java/io/github/wistefan/mapping/CacheSerdeableObjectMapper.java` (4-space indent), add a module to the builder that registers only `GeoQueryVO.class → new GeoQueryDeserializer()`, before `findAndAddModules()`.

To avoid duplicating the registration, extract it in `NgsiLdMappingModule`, e.g. a package-private/static helper or a small dedicated `SimpleModule` subclass (`GeoQueryModule`) that both use. `NgsiLdMappingModule` keeps exactly its current behaviour (same `MODULE_NAME`, still registers the `AdditionalPropertyMixin`). `EntityVOMapper`'s fail-fast check on `MODULE_NAME` must keep working. Don't add `AdditionalPropertyMixin` to the cache mapper.

Tests: in `src/test/java/io/github/wistefan/mapping/desc/EntityVOSerializerTest.java`, add a test that reproduces the ticket. Serialize and deserialize, through `EntityVOSerializer` with `new CacheSerdeableObjectMapper()`, a `SubscriptionVO` with only an `id`, and one with `geoQ` (Point) plus `entities`, `notification` (`NotificationParamsVO` with an endpoint URI) and `q`. Assert equality with the original.

Acceptance: the reproduction from the ticket (`serializer.deserialize(bytes, SubscriptionVO.class)`) no longer throws, and the existing `EntityVOSerializerTest` cases still pass.

### Step 3: Round-trip regression test over the top-level model types
Add `src/test/java/io/github/wistefan/mapping/desc/ModelRoundTripTest.java`, a single `@ParameterizedTest` with `@MethodSource` over the cross product of:
- **mappers:** `EntityVOSerializer(new CacheSerdeableObjectMapper())` and a hand-built `JsonMapper.builder().addModule(new NgsiLdMappingModule()).build()`. Hide them behind a small round-trip function so both share one assertion path.
- **values:**
  - `EntityVO`: bare; with a `PropertyVO`, a `RelationshipVO` and a `GeoPropertyVO` (location)
  - `SubscriptionVO`: bare (id only); with `geoQ` Point; with `geoQ` Polygon; fully populated (entities, watchedAttributes, q, notification)
  - `NotificationParamsVO`: with endpoint
  - `NotificationVO`: with one `EntityVO` in `data`

Each case serializes, deserializes to the same class and asserts `assertEquals(original, readBack)`. Where generated `equals` is too strict for a mapper (e.g. instant precision or additional-property handling on the hand-built mapper), compare the re-serialized JSON instead, and say why in a one-line comment. Don't drop the case. Use named constants for the URNs/ids.

If a case exposes another non-deserializable type, fix it in this step only if the fix is small and in the same spirit (module-level deserializer/mixin). Otherwise mark the case `@Disabled` with a reason and record it in the completion comment as a follow-up.

Acceptance: `mvn clean test` is green, and the new test fails on `main` for the `SubscriptionVO` cases (check by reasoning or by stashing the Step 1/2 changes).
