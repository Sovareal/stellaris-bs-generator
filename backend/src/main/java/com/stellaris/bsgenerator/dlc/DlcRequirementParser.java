package com.stellaris.bsgenerator.dlc;

import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a {@code playable} / {@code selectable} / {@code randomized} block (or a scripted trigger
 * body) into a {@link DlcExpr}. Never throws: anything it does not understand is simply not a DLC
 * gate.
 * <p>
 * Rules: the block is an AND of its children. Children unrelated to DLCs are ignored in an AND
 * (the entity is then offered slightly more often than in game, never less). Inside {@code OR},
 * {@code NOT} and {@code NOR} every member must be a DLC check; otherwise the whole group is
 * ignored, because dropping a non-DLC member there would wrongly restrict the entity.
 */
public final class DlcRequirementParser {

    private DlcRequirementParser() {}

    /** @return the DLC gate of the block, or null if it has none (base game content) */
    public static DlcExpr parse(ClausewitzNode block, DlcCatalog catalog) {
        if (block == null || !block.isBlock()) return null;
        var items = new ArrayList<DlcExpr>();
        for (var child : block.children()) {
            var expr = parseChild(child, catalog);
            if (expr != null) items.add(expr);
        }
        return DlcExpr.allOf(items);
    }

    /** A leaf like {@code host_has_dlc = "Name"} directly on an entity (species traits do this). */
    public static DlcExpr parseLeaf(ClausewitzNode node, DlcCatalog catalog) {
        return node != null && node.isLeaf() ? parseChild(node, catalog) : null;
    }

    private static DlcExpr parseChild(ClausewitzNode node, DlcCatalog catalog) {
        String key = node.key();
        if (key == null) return null;
        switch (key) {
            case "host_has_dlc", "local_has_dlc", "has_dlc" -> {
                return node.isLeaf() && node.value() != null ? catalog.has(node.value()) : null;
            }
            case "AND" -> {
                return node.isBlock() ? parse(node, catalog) : null;
            }
            case "OR" -> {
                var members = allMembers(node, catalog);
                return members == null ? null : DlcExpr.anyOf(members);
            }
            case "NOT", "NOR" -> {
                var members = allMembers(node, catalog);
                var inner = members == null ? null : DlcExpr.anyOf(members);
                return inner == null ? null : new DlcExpr.Not(inner);
            }
            default -> {
                if (!node.isLeaf() || node.value() == null) return null;
                var trigger = catalog.trigger(key);
                if (trigger == null) return null;
                return switch (node.value()) {
                    case "yes" -> trigger;
                    case "no" -> new DlcExpr.Not(trigger);
                    default -> null;
                };
            }
        }
    }

    /** Parsed members of an OR/NOT block, or null when any member is not a DLC check. */
    private static List<DlcExpr> allMembers(ClausewitzNode group, DlcCatalog catalog) {
        if (!group.isBlock()) return null;
        var members = new ArrayList<DlcExpr>();
        for (var member : group.children()) {
            String key = member.key();
            if (key == null || key.equals("text") || key.equals("always") || key.equals("optimize_memory")) continue;
            var expr = parseChild(member, catalog);
            if (expr == null) return null;
            members.add(expr);
        }
        return members;
    }
}
