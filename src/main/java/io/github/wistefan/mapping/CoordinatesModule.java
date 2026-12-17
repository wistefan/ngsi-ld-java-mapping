package io.github.wistefan.mapping;

import io.github.wistefan.mapping.mixins.GeoQueryMixin;
import io.github.wistefan.mapping.mixins.NoTypeInfoMixin;
import org.fiware.ngsi.model.CoordinatesVO;
import org.fiware.ngsi.model.GeoQueryCoordinatesInnerVO;
import org.fiware.ngsi.model.GeoQueryVO;
import tools.jackson.databind.module.SimpleModule;

/**
 * Makes the generated coordinate VOs (de)serializable: their DEDUCTION type info is ambiguous, because all of them
 * are plain arrays. Geometry VOs then read natively, GeoQuery coordinates by shape.
 */
public class CoordinatesModule extends SimpleModule {

	/** Name the module is registered with. */
	public static final String MODULE_NAME = "NgsiLdCoordinatesModule";

	public CoordinatesModule() {
		super(MODULE_NAME);
		register(this);
	}

	/** Applies the coordinate mixins and deserializers to the given module. */
	static void register(SimpleModule module) {
		module.setMixInAnnotation(CoordinatesVO.class, NoTypeInfoMixin.class);
		module.setMixInAnnotation(GeoQueryCoordinatesInnerVO.class, NoTypeInfoMixin.class);
		module.setMixInAnnotation(GeoQueryVO.class, GeoQueryMixin.class);
		module.addDeserializer(GeoQueryCoordinatesInnerVO.class, new GeoQueryCoordinateDeserializer());
	}
}
