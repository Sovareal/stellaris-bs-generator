package com.stellaris.bsgenerator.dlc;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A boolean formula over DLC ownership, built from the {@code host_has_dlc} / {@code has_x_dlc}
 * checks of a game entity's {@code playable} (or {@code selectable} / {@code randomized}) block.
 * <p>
 * The user states which DLCs they do NOT own ({@code disabled}); everything else counts as owned.
 */
public sealed interface DlcExpr {

    /** True if an entity gated by this formula may be offered when the given DLCs are disabled. */
    boolean isAvailable(Set<String> disabled);

    /** Adds every DLC named in a positive position (not under a {@link Not}) to {@code out}. */
    void collectNames(Set<String> out);

    /** Names of all DLCs this formula requires in some branch, in first-seen order. */
    default Set<String> names() {
        var out = new LinkedHashSet<String>();
        collectNames(out);
        return out;
    }

    /** Short label for the UI, e.g. {@code "Willpower"} or {@code "Megacorp or Willpower"}. */
    default String display() {
        return String.join(" or ", names());
    }

    /** A formula that only says "this DLC must be absent", e.g. the civic that replaces a DLC feature. */
    default boolean isPureNegation() {
        return this instanceof Not;
    }

    record Has(String name) implements DlcExpr {
        @Override public boolean isAvailable(Set<String> disabled) { return !disabled.contains(name); }
        @Override public void collectNames(Set<String> out) { out.add(name); }
    }

    record AnyOf(List<DlcExpr> items) implements DlcExpr {
        @Override public boolean isAvailable(Set<String> disabled) {
            return items.isEmpty() || items.stream().anyMatch(i -> i.isAvailable(disabled));
        }
        @Override public void collectNames(Set<String> out) { items.forEach(i -> i.collectNames(out)); }
    }

    record AllOf(List<DlcExpr> items) implements DlcExpr {
        @Override public boolean isAvailable(Set<String> disabled) {
            return items.stream().allMatch(i -> i.isAvailable(disabled));
        }
        @Override public void collectNames(Set<String> out) { items.forEach(i -> i.collectNames(out)); }
    }

    record Not(DlcExpr item) implements DlcExpr {
        @Override public boolean isAvailable(Set<String> disabled) { return !item.isAvailable(disabled); }
        @Override public void collectNames(Set<String> out) { /* negative position: not a requirement */ }
    }

    /** All of the items; null when there are none, the item itself when there is one. */
    static DlcExpr allOf(List<DlcExpr> items) {
        if (items.isEmpty()) return null;
        return items.size() == 1 ? items.getFirst() : new AllOf(List.copyOf(items));
    }

    /** Any of the items; null when there are none, the item itself when there is one. */
    static DlcExpr anyOf(List<DlcExpr> items) {
        if (items.isEmpty()) return null;
        return items.size() == 1 ? items.getFirst() : new AnyOf(List.copyOf(items));
    }
}
