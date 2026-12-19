package com.stellaris.bsgenerator.swap;

import java.util.Set;

/** The parts of an empire that decide which display-name variant of a civic or authority applies at creation. */
public record SwapContext(Set<String> civics, String origin, String speciesClass, boolean nomadic) {
    public static final SwapContext EMPTY = new SwapContext(Set.of(), null, null, false);
}
