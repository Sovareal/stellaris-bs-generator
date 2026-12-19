package com.stellaris.bsgenerator.swap;

import com.stellaris.bsgenerator.dlc.DlcCatalog;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses a swap {@code trigger = { ... }} block. Children are ANDed. Scripted triggers (is_wilderness_empire, ...) are
 * resolved through the game's scripted trigger definitions; DLC checks assume the DLC is owned. Never throws: what is not
 * understood becomes {@link SwapCondition.Never}.
 */
public final class SwapConditionParser {

    private static final int MAX_DEPTH = 8;

    private SwapConditionParser() {}

    public static SwapCondition parse(ClausewitzNode trigger, DlcCatalog catalog) {
        if (trigger == null || !trigger.isBlock()) return new SwapCondition.Never();
        return all(trigger, catalog, 0);
    }

    private static SwapCondition all(ClausewitzNode block, DlcCatalog catalog, int depth) {
        var items = new ArrayList<SwapCondition>();
        for (var child : block.children()) {
            var c = parseChild(child, catalog, depth);
            if (c != null) items.add(c);
        }
        if (items.isEmpty()) return new SwapCondition.Always();
        return items.size() == 1 ? items.getFirst() : new SwapCondition.All(List.copyOf(items));
    }

    private static List<SwapCondition> members(ClausewitzNode block, DlcCatalog catalog, int depth) {
        var items = new ArrayList<SwapCondition>();
        for (var child : block.children()) {
            var c = parseChild(child, catalog, depth);
            if (c != null) items.add(c);
        }
        return items;
    }

    /** @return the condition, or null for a child that is neutral (comments, scope-validity checks) */
    private static SwapCondition parseChild(ClausewitzNode node, DlcCatalog catalog, int depth) {
        String key = node.key();
        if (key == null) return null;
        String value = node.isLeaf() ? node.value() : null;
        switch (key) {
            case "is_scope_valid", "exists", "text", "always" -> {
                return key.equals("always") && "no".equals(value) ? new SwapCondition.Never() : null;
            }
            case "has_valid_civic", "has_civic" -> {
                return value == null ? new SwapCondition.Never() : new SwapCondition.HasCivic(value);
            }
            case "has_origin" -> {
                return value == null ? new SwapCondition.Never() : new SwapCondition.HasOrigin(value);
            }
            case "host_has_dlc", "local_has_dlc", "has_dlc" -> {
                return new SwapCondition.Always();   // assume every DLC is owned
            }
            case "is_species_class" -> {
                return value == null ? new SwapCondition.Never() : new SwapCondition.SpeciesClass(value);
            }
            case "is_nomadic" -> {
                return new SwapCondition.Nomadic("yes".equals(value));
            }
            case "AND" -> {
                return node.isBlock() ? all(node, catalog, depth) : new SwapCondition.Never();
            }
            case "OR" -> {
                if (!node.isBlock()) return new SwapCondition.Never();
                var m = members(node, catalog, depth);
                return m.isEmpty() ? new SwapCondition.Never() : new SwapCondition.Any(List.copyOf(m));
            }
            case "NOT", "NOR" -> {
                if (!node.isBlock()) return new SwapCondition.Never();
                var m = members(node, catalog, depth);
                return m.isEmpty() ? null : new SwapCondition.Not(new SwapCondition.Any(List.copyOf(m)));
            }
            default -> {
                if (value == null || !("yes".equals(value) || "no".equals(value))) return new SwapCondition.Never();
                // a scripted trigger (is_wilderness_empire, is_hospitality_servitor_empire, has_x_dlc, ...) is
                // resolved through its definition; DLC checks inside it count as owned
                var def = depth < MAX_DEPTH ? catalog.triggerDefinition(key) : null;
                SwapCondition inner;
                if (def != null) {
                    inner = all(def, catalog, depth + 1);
                } else if (catalog.trigger(key) != null) {
                    inner = new SwapCondition.Always();   // DLC trigger known only from the built-in fallback table
                } else {
                    return new SwapCondition.Never();     // country flags, scopes and other in-game state
                }
                return "yes".equals(value) ? inner : new SwapCondition.Not(inner);
            }
        }
    }
}
