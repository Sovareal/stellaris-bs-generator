package com.stellaris.bsgenerator.model;

/**
 * Extra species trait points and trait picks that an origin or civic grants to one species archetype
 * (modifiers like {@code BIOLOGICAL_species_trait_points_add} and {@code BIOLOGICAL_species_trait_picks_add}).
 */
public record TraitBudgetBonus(int points, int picks) {

    public static final TraitBudgetBonus NONE = new TraitBudgetBonus(0, 0);

    public TraitBudgetBonus plus(TraitBudgetBonus other) {
        return new TraitBudgetBonus(points + other.points, picks + other.picks);
    }

    public TraitBudgetBonus max(TraitBudgetBonus other) {
        return new TraitBudgetBonus(Math.max(points, other.points), Math.max(picks, other.picks));
    }
}
