package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.model.Origin;
import com.stellaris.bsgenerator.model.SpeciesArchetype;
import com.stellaris.bsgenerator.model.TraitBudgetBonus;

import java.util.List;

/**
 * The species trait budget an empire really has: the archetype's base points and picks plus what its origin
 * and civics grant (Overtuned +2 points and +1 pick, Evolutionary Predators +1 pick, Natural Design +2 and +2).
 * Bonuses are keyed by archetype, so the Mechanists and Shroud-Forged bonuses, which belong to robot pops,
 * never touch the founder species.
 */
final class TraitBudget {

    private TraitBudget() {}

    /** The archetype with the origin and civic bonuses folded into its points and maximum picks. */
    static SpeciesArchetype apply(SpeciesArchetype base, Origin origin, List<Civic> civics) {
        var bonus = TraitBudgetBonus.NONE;
        for (String key : keys(base)) {
            if (origin != null) bonus = bonus.plus(origin.traitBonuses().getOrDefault(key, TraitBudgetBonus.NONE));
            for (var civic : civics) {
                bonus = bonus.plus(civic.traitBonuses().getOrDefault(key, TraitBudgetBonus.NONE));
            }
        }
        if (bonus.equals(TraitBudgetBonus.NONE)) return base;
        return new SpeciesArchetype(base.id(),
                Math.max(0, base.traitPoints() + bonus.points()),
                Math.max(0, base.maxTraits() + bonus.picks()),
                base.robotic(), base.budgetParent());
    }

    /** The archetype itself, plus the one whose budget it shares (LITHOID shares BIOLOGICAL's). */
    private static List<String> keys(SpeciesArchetype base) {
        return base.budgetParent() == null ? List.of(base.id()) : List.of(base.id(), base.budgetParent());
    }
}
