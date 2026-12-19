package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.swap.NameSwap;

import java.util.List;
import java.util.Map;

public record Civic(
        String id,
        RequirementBlock potential,
        RequirementBlock possible,
        boolean pickableAtStart,
        int randomWeight,
        SecondarySpeciesConfig secondarySpecies,
        List<String> enforcedTraitIds,
        List<String> requiredShipsetIds,
        List<String> excludedShipsetIds,
        /** DLC gate of this civic, or null if base-game. */
        DlcExpr dlcRequirement,
        /** Display-name variants (Mutagenic Spas, Hospitality Servitor, Terravore, ...) from swap_type blocks. */
        List<NameSwap> nameSwaps,
        /** Species trait points and picks granted per archetype (Natural Design). */
        Map<String, TraitBudgetBonus> traitBonuses
) {}
