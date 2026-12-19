package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

public record Origin(
        String id,
        RequirementBlock potential,
        RequirementBlock possible,
        @Nullable DlcExpr dlcRequirement,
        int randomWeight,
        SecondarySpeciesConfig secondarySpecies,
        List<String> enforcedTraitIds,
        String iconPath,
        String habitabilityPreference,
        List<String> requiredShipsetIds,
        List<String> excludedShipsetIds,
        @Nullable String nomadicNameKey,
        /** Extra civic slots granted by the origin (Great Mosaic: +1). From modifier country_government_civic_points_add. */
        int extraCivicSlots,
        /** Species trait points and picks granted per archetype (Overtuned, Evolutionary Predators, ...). */
        Map<String, TraitBudgetBonus> traitBonuses
) {}
