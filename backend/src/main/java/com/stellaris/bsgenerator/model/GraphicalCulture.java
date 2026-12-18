package com.stellaris.bsgenerator.model;

import com.stellaris.bsgenerator.dlc.DlcExpr;

/**
 * A player-selectable graphical culture (shipset).
 *
 * @param id e.g. "mammalian_01", "humanoid_01", "lithoid_01"
 * @param dlcRequirement DLC gate (selectable and randomized), or null for base-game shipsets
 */
public record GraphicalCulture(
        String id,
        DlcExpr dlcRequirement
) {
    public GraphicalCulture(String id) {
        this(id, null);
    }
}
