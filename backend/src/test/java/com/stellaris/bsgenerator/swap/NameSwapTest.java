package com.stellaris.bsgenerator.swap;

import com.stellaris.bsgenerator.dlc.DlcCatalog;
import com.stellaris.bsgenerator.parser.ast.ClausewitzParser;
import com.stellaris.bsgenerator.parser.token.Tokenizer;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NameSwapTest {

    private static SwapCondition parse(String trigger) {
        var root = ClausewitzParser.parse(Tokenizer.tokenize("trigger = { " + trigger + " }"), new HashMap<>());
        return SwapConditionParser.parse(root.child("trigger").orElseThrow(), DlcCatalog.fallback());
    }

    private static SwapContext ctx(Set<String> civics, String origin, String cls, boolean nomadic) {
        return new SwapContext(civics, origin, cls, nomadic);
    }

    @Test
    void hasValidCivicSwap() {
        var c = parse("has_valid_civic = civic_machine_servitor");
        assertTrue(c.test(ctx(Set.of("civic_machine_servitor"), null, null, false)));
        assertFalse(c.test(ctx(Set.of("civic_machine_builder"), null, null, false)));
    }

    @Test
    void originSpeciesClassAndNomadicConditionsAreAnded() {
        var c = parse("is_species_class = LITHOID has_origin = origin_default is_nomadic = no");
        assertTrue(c.test(ctx(Set.of(), "origin_default", "LITHOID", false)));
        assertFalse(c.test(ctx(Set.of(), "origin_default", "LITHOID", true)));
        assertFalse(c.test(ctx(Set.of(), "origin_default", "MAM", false)));
    }

    @Test
    void notAndOr() {
        var c = parse("OR = { has_origin = a has_origin = b } NOT = { has_civic = x }");
        assertTrue(c.test(ctx(Set.of(), "b", null, false)));
        assertFalse(c.test(ctx(Set.of("x"), "b", null, false)));
        assertFalse(c.test(ctx(Set.of(), "c", null, false)));
    }

    @Test
    void inGameStateNeverMatchesButNegationOfItDoes() {
        // country flags are unknown at creation: a swap that needs one never applies; NOT of one holds
        assertFalse(parse("has_country_flag = something").test(SwapContext.EMPTY));
        assertTrue(parse("NOT = { has_country_flag = something }").test(SwapContext.EMPTY));
        assertFalse(parse("is_scope_valid = yes has_country_flag = x").test(SwapContext.EMPTY));
        assertTrue(parse("is_scope_valid = yes exists = this").test(SwapContext.EMPTY));
    }

    @Test
    void firstMatchingSwapWins() {
        var swaps = List.of(
                new NameSwap("first", new SwapCondition.HasOrigin("o")),
                new NameSwap("second", new SwapCondition.Always()));
        assertEquals("first", NameSwap.resolve(swaps, ctx(Set.of(), "o", null, false)).orElseThrow());
        assertEquals("second", NameSwap.resolve(swaps, ctx(Set.of(), "p", null, false)).orElseThrow());
        assertTrue(NameSwap.resolve(List.of(), SwapContext.EMPTY).isEmpty());
    }
}
