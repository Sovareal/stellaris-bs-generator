package com.stellaris.bsgenerator.swap;

import java.util.List;

/**
 * Condition of a game {@code swap_type} / {@code advanced_authority_swap} trigger, limited to what is known when an
 * empire is created. Anything the generator cannot know (country flags, scopes, in-game state) parses to {@link Never},
 * so such a swap simply never applies.
 */
public sealed interface SwapCondition {

    boolean test(SwapContext ctx);

    record Always() implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return true; }
    }

    record Never() implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return false; }
    }

    record HasCivic(String id) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return ctx.civics().contains(id); }
    }

    record HasOrigin(String id) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return id.equals(ctx.origin()); }
    }

    record SpeciesClass(String id) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return id.equals(ctx.speciesClass()); }
    }

    record Nomadic(boolean value) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return ctx.nomadic() == value; }
    }

    record Not(SwapCondition inner) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return !inner.test(ctx); }
    }

    record All(List<SwapCondition> items) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return items.stream().allMatch(i -> i.test(ctx)); }
    }

    record Any(List<SwapCondition> items) implements SwapCondition {
        @Override public boolean test(SwapContext ctx) { return items.stream().anyMatch(i -> i.test(ctx)); }
    }
}
