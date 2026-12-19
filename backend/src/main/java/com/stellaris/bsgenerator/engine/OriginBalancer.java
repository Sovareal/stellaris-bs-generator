package com.stellaris.bsgenerator.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Fits selection weights so that every origin is generated at about the same rate, as far as it is available at all.
 * <p>
 * An origin is only offered in some empire configurations (nomadic, gestalt, a species class, ethics, civics). Given
 * sampled configurations ({@code compatibleSets}: the origins compatible with each one), the chance that origin i is
 * picked is {@code mean over samples (i in set ? w_i / sum of w in set : 0)}. The weights are adjusted until that chance
 * reaches {@code min(1 / number of origins, 97 percent of the share of samples where i is available at all)}.
 * This replaces hand tuned promotion tiers and per-origin overrides: new origins from a game update are balanced
 * automatically.
 */
final class OriginBalancer {

    private static final int ITERATIONS = 150;
    private static final double STEP = 0.7;
    private static final double MIN_WEIGHT = 1e-3;
    private static final double MAX_WEIGHT = 1e4;

    private OriginBalancer() {}

    /** Result of a fit: integer weights (scaled by 1000) and the diagnostics the tests print. */
    record Fit(Map<String, Integer> weights, Map<String, Double> availability, Map<String, Double> expectedRate) {}

    static Fit fit(List<List<String>> compatibleSets) {
        var ids = new LinkedHashSet<String>();
        compatibleSets.forEach(ids::addAll);
        int n = compatibleSets.size();
        var availability = new HashMap<String, Double>();
        for (String id : ids) {
            long count = compatibleSets.stream().filter(s -> s.contains(id)).count();
            availability.put(id, n == 0 ? 0.0 : (double) count / n);
        }
        double uniform = ids.isEmpty() ? 0 : 1.0 / ids.size();
        var weight = new HashMap<String, Double>();
        ids.forEach(id -> weight.put(id, 1.0));
        var rate = new HashMap<String, Double>();

        for (int iter = 0; iter < ITERATIONS && n > 0; iter++) {
            rate.clear();
            for (var set : compatibleSets) {
                if (set.isEmpty()) continue;
                double total = 0;
                for (String id : set) total += weight.get(id);
                for (String id : set) rate.merge(id, weight.get(id) / total / n, Double::sum);
            }
            for (String id : ids) {
                double target = Math.min(uniform, 0.97 * availability.get(id));
                double r = Math.max(rate.getOrDefault(id, 0.0), 1e-9);
                double w = weight.get(id) * Math.pow(target / r, STEP);
                weight.put(id, Math.min(MAX_WEIGHT, Math.max(MIN_WEIGHT, w)));
            }
        }
        // final expected rates with the final weights
        rate.clear();
        for (var set : compatibleSets) {
            if (set.isEmpty()) continue;
            double total = 0;
            for (String id : set) total += weight.get(id);
            for (String id : set) rate.merge(id, weight.get(id) / total / n, Double::sum);
        }
        var ints = new HashMap<String, Integer>();
        weight.forEach((id, w) -> ints.put(id, (int) Math.max(1, Math.round(w * 1000))));
        return new Fit(Map.copyOf(ints), Map.copyOf(availability), Map.copyOf(new HashMap<>(rate)));
    }

    /** Ids sorted by expected rate, lowest first (diagnostics). */
    static List<String> lowestFirst(Fit fit) {
        var list = new ArrayList<>(fit.expectedRate().keySet());
        list.sort((a, b) -> Double.compare(fit.expectedRate().get(a), fit.expectedRate().get(b)));
        return list;
    }
}
