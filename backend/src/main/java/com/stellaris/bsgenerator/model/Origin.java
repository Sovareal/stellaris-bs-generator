package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import org.springframework.lang.Nullable;

import java.util.List;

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
        @Nullable String nomadicNameKey
) {}
