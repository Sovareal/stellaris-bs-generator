package com.stellaris.bsgenerator.engine;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class OriginBalancerTest {

    private static List<List<String>> samples(int n, long seed, java.util.function.Function<Random, List<String>> gen) {
        var r = new Random(seed);
        var list = new ArrayList<List<String>>();
        for (int i = 0; i < n; i++) list.add(gen.apply(r));
        return list;
    }

    @Test
    void evensOutOriginsThatAreAvailableInVeryDifferentShares() {
        // common is always available; rare in 20 percent of the samples; tiny in 5 percent; a and b always
        var sets = samples(5000, 1, r -> {
            var s = new ArrayList<>(List.of("common", "a", "b"));
            if (r.nextDouble() < 0.20) s.add("rare");
            if (r.nextDouble() < 0.05) s.add("tiny");
            return s;
        });
        var fit = OriginBalancer.fit(sets);
        double uniform = 1.0 / 5;
        // rare is available 20 percent of the time: its even share (0.2) is also its ceiling, it reaches nearly all of it
        assertTrue(fit.expectedRate().get("rare") > 0.18 && fit.expectedRate().get("rare") <= 0.2 + 1e-9,
                "rare reaches its even share, got " + fit.expectedRate().get("rare"));
        // what the scarce origin cannot use is shared evenly by the origins that are always available
        assertEquals(fit.expectedRate().get("common"), fit.expectedRate().get("a"), 0.01);
        assertEquals(fit.expectedRate().get("common"), fit.expectedRate().get("b"), 0.01);
        assertTrue(fit.expectedRate().get("common") > uniform, "leftover share goes to the always available origins " + fit.expectedRate());
        // tiny is only available 5 percent of the time, so it gets what it can (about 97 percent of that)
        assertEquals(0.97 * fit.availability().get("tiny"), fit.expectedRate().get("tiny"), 0.004,
                "tiny gets about 97 percent of the share of configurations where it exists");
        assertTrue(fit.weights().get("tiny") > fit.weights().get("common"), "the scarce origin is weighted up " + fit.weights());
        assertEquals(1.0, fit.expectedRate().values().stream().mapToDouble(Double::doubleValue).sum(), 1e-6);
    }

    @Test
    void isDeterministicAndHandlesEmptyInput() {
        var sets = samples(800, 7, r -> r.nextBoolean() ? List.of("x", "y") : List.of("y", "z"));
        assertEquals(OriginBalancer.fit(sets).weights(), OriginBalancer.fit(sets).weights());
        var empty = OriginBalancer.fit(List.of());
        assertTrue(empty.weights().isEmpty());
        var oneOnly = OriginBalancer.fit(List.of(List.of("only"), List.of("only")));
        assertEquals(1.0, oneOnly.expectedRate().get("only"), 1e-9);
    }
}
