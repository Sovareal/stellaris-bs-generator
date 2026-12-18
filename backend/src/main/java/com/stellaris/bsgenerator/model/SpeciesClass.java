package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.dlc.DlcExpr;

/**
 * A species class (e.g., MAM, REP, LITHOID, MACHINE) that determines the
 * visual appearance and trait availability of a species. Each species class
 * belongs to a species archetype.
 */
public record SpeciesClass(
        String id,
        String archetype,
        /** DLC gate of this species class (playable and randomized), or null if base-game. */
        DlcExpr dlcRequirement
) {}
