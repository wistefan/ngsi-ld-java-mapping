package io.github.wistefan.mapping.mixins;

import io.github.wistefan.mapping.GeoQueryCoordinatesDeserializer;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

/**
 * Binds the GeoQuery coordinates to a deserializer that also accepts the NGSI-LD String form.
 */
public abstract class GeoQueryMixin {

	@JsonDeserialize(using = GeoQueryCoordinatesDeserializer.class)
	private List<GeoQueryCoordinatesInnerVO> coordinates;
}
