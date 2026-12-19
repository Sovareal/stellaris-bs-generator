package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.model.Origin;
import com.stellaris.bsgenerator.model.requirement.Requirement;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.model.requirement.RequirementCategory;

import java.util.List;
import java.util.stream.Stream;

/**
 * Homeworld planet class restrictions declared by civics and origins ({@code preferred_planet_class}: Agrarian Idyll,
 * Catalytic Processing, Anglers, Tree of Life and others forbid a Volcanic homeworld). The homeworld is picked after
 * civics and origin, so it is chosen among the classes they allow.
 */
final class PlanetClassRules {

    private PlanetClassRules() {}

    /** True if the origin and every civic accept the given planet class as the homeworld. */
    static boolean allows(Origin origin, List<Civic> civics, String planetClassId) {
        return Stream.concat(
                        Stream.of(origin.potential(), origin.possible()),
                        civics.stream().flatMap(c -> Stream.of(c.potential(), c.possible())))
                .allMatch(block -> allows(block, planetClassId));
    }

    static boolean allows(RequirementBlock block, String planetClassId) {
        if (block == null) return true;
        for (Requirement r : block.get(RequirementCategory.PLANET_CLASS)) {
            boolean ok = switch (r) {
                case Requirement.Value v -> v.value().equals(planetClassId);
                case Requirement.Not n -> !n.value().equals(planetClassId);
                case Requirement.Nor n -> !n.values().contains(planetClassId);
                case Requirement.Or o -> o.values().contains(planetClassId);
            };
            if (!ok) return false;
        }
        return true;
    }
}
