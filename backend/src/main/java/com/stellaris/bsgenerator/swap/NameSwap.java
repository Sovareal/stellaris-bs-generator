package com.stellaris.bsgenerator.swap;

import java.util.List;
import java.util.Optional;

/**
 * A display-name variant: when {@code when} holds, the entity is shown under {@code nameKey} instead of its own id
 * (Rogue Servitor turns Hyper Lubrication Basin into Mutagenic Spas; the Wilderness origin renames the hive civics and
 * Hive Mind into Mutualistic Intelligence).
 */
public record NameSwap(String nameKey, SwapCondition when) {

    /** The key to display for an entity, or empty when no swap applies. The first matching swap wins, as in the game. */
    public static Optional<String> resolve(List<NameSwap> swaps, SwapContext ctx) {
        for (var swap : swaps) {
            if (swap.when().test(ctx)) return Optional.of(swap.nameKey());
        }
        return Optional.empty();
    }
}
