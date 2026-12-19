package com.stellaris.bsgenerator.model;

import org.springframework.lang.Nullable;

public record SpeciesArchetype(
        String id,
        int traitPoints,
        int maxTraits,
        boolean robotic,
        /** Archetype whose trait budget (and its modifiers) this one shares: LITHOID uses BIOLOGICAL. */
        @Nullable String budgetParent
) {}
