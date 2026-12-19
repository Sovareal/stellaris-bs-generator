package com.stellaris.bsgenerator.model;

import java.util.List;

public record Ethic(
        String id,
        int cost,
        String category,
        boolean isFanatic,
        boolean isGestalt,
        String regularVariant,
        String fanaticVariant,
        List<String> tags,
        int randomWeight
) {
    /**
     * Absolute tier (cost 3, one ethic uses the whole budget). Not selectable at empire creation,
     * so generation must never pick it, whatever its random weight says.
     */
    public boolean absolute() {
        return cost >= 3 && !isGestalt;
    }
}
