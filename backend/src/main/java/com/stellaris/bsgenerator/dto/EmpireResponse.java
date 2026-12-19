package com.stellaris.bsgenerator.dto;

import com.stellaris.bsgenerator.engine.GeneratedEmpire;
import com.stellaris.bsgenerator.engine.GenerationSession;
import com.stellaris.bsgenerator.parser.LocalizationService;
import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record EmpireResponse(
        List<EthicDto> ethics,
        AuthorityDto authority,
        List<CivicDto> civics,
        OriginDto origin,
        ArchetypeDto speciesArchetype,
        String speciesClass,
        @Nullable String speciesClassName,
        List<TraitDto> speciesTraits,
        int traitPointsUsed,
        int traitPointsBudget,
        PlanetClassDto homeworld,
        PlanetClassDto habitabilityPreference,
        String shipset,
        @Nullable String shipsetName,
        LeaderDto leader,
        @Nullable SecondarySpeciesDto secondarySpecies,
        Map<String, Boolean> rerollsAvailable,
        boolean nomadic,
        @Nullable String arkshipType
) {
    public static EmpireResponse from(GeneratedEmpire empire, GenerationSession session, LocalizationService loc,
                                       boolean nomadsAvailable) {
        return from(empire, session, loc, nomadsAvailable, id -> false);
    }

    public static EmpireResponse from(GeneratedEmpire empire, GenerationSession session, LocalizationService loc,
                                       boolean nomadsAvailable, java.util.function.Predicate<String> isCivicId) {
        var swapContext = new com.stellaris.bsgenerator.swap.SwapContext(
                empire.civics().stream().map(c -> c.id()).collect(java.util.stream.Collectors.toSet()),
                empire.origin().id(), empire.speciesClass(), empire.nomadic());
        var originEnforcedIds = new java.util.HashSet<>(empire.origin().enforcedTraitIds());
        var civicEnforcedIds = new java.util.HashSet<String>();
        for (var civic : empire.civics()) {
            civicEnforcedIds.addAll(civic.enforcedTraitIds());
        }
        var traitDtos = empire.speciesTraits().stream()
                .map(t -> originEnforcedIds.contains(t.id())
                        ? (t.cost() == 0 ? TraitDto.fromFreeEnforced(t, loc) : TraitDto.fromEnforced(t, loc))
                        : civicEnforcedIds.contains(t.id())
                            ? (t.cost() == 0 ? TraitDto.fromFreeEnforced(t, loc) : TraitDto.fromEnforced(t, loc))
                        : TraitDto.from(t, loc))
                .toList();

        return new EmpireResponse(
                empire.ethics().stream().map(e -> EthicDto.from(e, loc)).toList(),
                AuthorityDto.from(empire.authority(), swapContext, loc),
                empire.civics().stream().map(c -> CivicDto.from(c, swapContext, loc, isCivicId)).toList(),
                OriginDto.from(empire.origin(), loc, empire.nomadic()),
                ArchetypeDto.from(empire.speciesArchetype(), loc),
                empire.speciesClass(),
                loc.getDisplayName(empire.speciesClass()),
                traitDtos,
                empire.traitPointsUsed(),
                empire.traitPointsBudget(),
                PlanetClassDto.from(empire.homeworld(), loc),
                PlanetClassDto.from(empire.habitabilityPreference(), loc),
                empire.shipset().id(),
                loc.getDisplayName(empire.shipset().id()),
                LeaderDto.from(empire.leaderClass(), empire.leaderTraits(), loc, empire.origin().id()),
                SecondarySpeciesDto.from(empire.secondarySpecies(), loc),
                buildRerollMap(empire, session, nomadsAvailable),
                empire.nomadic(),
                empire.arkshipType()
        );
    }

    private static Map<String, Boolean> buildRerollMap(GeneratedEmpire empire, GenerationSession session, boolean nomadsAvailable) {
        boolean available = session.canReroll();
        var map = new LinkedHashMap<String, Boolean>();
        map.put("ethics", available);
        map.put("authority", available);
        // one reroll slot per civic the empire actually has (Great Mosaic has 3)
        for (int i = 1; i <= empire.civics().size(); i++) {
            map.put("civic" + i, available);
        }
        map.put("origin", available);
        if (empire.nomadic()) {
            map.put("arkship_type", available);
        } else {
            map.put("homeworld", available);
        }
        map.put("shipset", available);
        map.put("leader", available);
        if (empire.secondarySpecies() != null) {
            map.put("secondaryspecies", available);
        }
        if (empire.nomadic() || nomadsAvailable) {
            map.put("nomadic", available);
        }
        return map;
    }
}
