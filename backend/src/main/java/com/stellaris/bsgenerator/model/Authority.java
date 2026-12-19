package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.swap.NameSwap;

import java.util.List;

public record Authority(
        String id,
        String electionType,
        boolean hasHeir,
        RequirementBlock potential,
        RequirementBlock possible,
        int randomWeight,
        boolean isGestalt,
        /** Display-name variants from advanced_authority_swap blocks (Mutualistic Intelligence). */
        List<NameSwap> nameSwaps
) {}
