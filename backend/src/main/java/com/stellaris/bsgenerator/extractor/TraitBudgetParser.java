package com.stellaris.bsgenerator.extractor;

import com.stellaris.bsgenerator.model.TraitBudgetBonus;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads the species trait budget modifiers of an origin or civic:
 * {@code BIOLOGICAL_species_trait_points_add = 2}, {@code ROBOT_species_trait_picks_add = 1} and so on.
 * The prefix names the species archetype the bonus applies to.
 */
final class TraitBudgetParser {

    private static final String POINTS = "_species_trait_points_add";
    private static final String PICKS = "_species_trait_picks_add";

    private TraitBudgetParser() {}

    /**
     * Bonuses per archetype from the entity's own modifier blocks. A civic can also carry the modifier inside
     * its swap_type variants (Natural Design for hive minds); variants are alternatives, so the largest wins
     * instead of adding up.
     */
    static Map<String, TraitBudgetBonus> parse(ClausewitzNode node) {
        var result = new HashMap<String, TraitBudgetBonus>();
        for (var modifier : node.children("modifier")) {
            merge(result, read(modifier), false);
        }
        for (var swap : node.children("swap_type")) {
            for (var modifier : swap.children("modifier")) {
                merge(result, read(modifier), true);
            }
        }
        result.values().removeIf(b -> b.equals(TraitBudgetBonus.NONE));
        return Map.copyOf(result);
    }

    private static Map<String, TraitBudgetBonus> read(ClausewitzNode modifier) {
        var found = new HashMap<String, TraitBudgetBonus>();
        for (var child : modifier.children()) {
            String key = child.key();
            if (key == null || !child.isLeaf()) continue;
            boolean points = key.endsWith(POINTS);
            boolean picks = key.endsWith(PICKS);
            if (!points && !picks) continue;
            String archetype = key.substring(0, key.length() - (points ? POINTS : PICKS).length());
            int amount = modifier.childInt(key, 0);
            var add = points ? new TraitBudgetBonus(amount, 0) : new TraitBudgetBonus(0, amount);
            found.merge(archetype, add, TraitBudgetBonus::plus);
        }
        return found;
    }

    private static void merge(Map<String, TraitBudgetBonus> into, Map<String, TraitBudgetBonus> from, boolean alternative) {
        from.forEach((archetype, bonus) ->
                into.merge(archetype, bonus, alternative ? TraitBudgetBonus::max : TraitBudgetBonus::plus));
    }
}
