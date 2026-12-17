package io.github.wistefan.mapping.mixins;

import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Switches off the generated DEDUCTION type info, which is ambiguous for the coordinate VOs.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
public interface NoTypeInfoMixin {
}
