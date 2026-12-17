package io.github.wistefan.mapping;

import com.fasterxml.jackson.annotation.JsonValue;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;

/**
 * Numeric GeoQuery coordinate (e.g. of a Point query), which no generated VO can hold. Written as a bare number.
 */
public record GeoQueryNumericCoordinate(Number value) implements GeoQueryCoordinatesInnerVO {

	@JsonValue
	@Override
	public Number value() {
		return value;
	}
}
