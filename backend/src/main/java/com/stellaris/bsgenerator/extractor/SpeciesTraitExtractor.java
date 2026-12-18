package com.stellaris.bsgenerator.extractor;

import com.stellaris.bsgenerator.dlc.DlcCatalog;
import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.dlc.DlcRequirementParser;
import com.stellaris.bsgenerator.model.SpeciesTrait;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
public class SpeciesTraitExtractor {

    public List<SpeciesTrait> extract(ClausewitzNode root) {
        return extract(root, DlcCatalog.fallback());
    }

    public List<SpeciesTrait> extract(ClausewitzNode root, DlcCatalog catalog) {
        List<SpeciesTrait> traits = new ArrayList<>();

        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;

            String id = node.key();

            // Must have allowed_archetypes (skips leader traits)
            var archetypesNode = node.child("allowed_archetypes").orElse(null);
            if (archetypesNode == null) continue;

            // Must have cost field (skips habitability-only traits)
            var costNode = node.child("cost").orElse(null);
            if (costNode == null) continue;

            // Skip traits with initial = no (cyborg, presapient traits)
            if (!node.childBool("initial", true)) continue;

            // Skip auto-mod traits (some don't have initial = no but have auto_mod = yes)
            if (node.childBool("auto_mod", false)) continue;

            // Skip background traits that are not addable in the species editor (species_potential_add = { always = no })
            if (node.child("species_potential_add")
                    .map(p -> !p.childBool("always", true))
                    .orElse(false)) continue;

            // Parse cost: either leaf (cost = 2) or block (cost = { base = 3 })
            int cost = parseCost(costNode);

            List<String> allowedArchetypes = archetypesNode.bareValues();

            // Parse species_class restriction (e.g., species_class = { AQUATIC ART REP })
            List<String> allowedSpeciesClasses = node.child("species_class")
                    .map(ClausewitzNode::bareValues).orElse(List.of());

            // Parse allowed_planet_classes (e.g., allowed_planet_classes = { pc_ocean })
            List<String> allowedPlanetClasses = node.child("allowed_planet_classes")
                    .map(ClausewitzNode::bareValues).orElse(List.of());

            // Parse opposites: either bare values or quoted strings, plus trait exclusions
            // declared as `species_potential_add = { NOT = { has_trait = X } } }` (e.g. Cyborg:
            // Loyalty Circuits vs. Hive Mind) -- a second, independent conflict mechanism games
            // use besides the `opposites` list.
            List<String> opposites = mergeOpposites(
                    node.child("opposites").map(this::parseOpposites).orElse(List.of()),
                    node.child("species_potential_add").orElse(null));

            boolean randomized = node.childBool("randomized", true);

            // DLC gate: inside playable = { ... } or as a top-level host_has_dlc / has_x_dlc on the trait
            var dlcParts = new ArrayList<DlcExpr>();
            dlcParts.add(DlcRequirementParser.parse(node.child("playable").orElse(null), catalog));
            for (var child : node.children()) {
                dlcParts.add(DlcRequirementParser.parseLeaf(child, catalog));
            }
            DlcExpr dlcRequirement = DlcExpr.allOf(dlcParts.stream().filter(java.util.Objects::nonNull).toList());

            List<String> tags = node.child("tags")
                    .map(ClausewitzNode::bareValues)
                    .orElse(List.of());

            List<String> allowedOrigins = node.child("allowed_origins")
                    .map(ClausewitzNode::bareValues).orElse(List.of());
            List<String> forbiddenOrigins = node.child("forbidden_origins")
                    .map(ClausewitzNode::bareValues).orElse(List.of());
            List<String> allowedCivics = node.child("allowed_civics")
                    .map(ClausewitzNode::bareValues).orElse(List.of());
            List<String> forbiddenCivics = node.child("forbidden_civics")
                    .map(ClausewitzNode::bareValues).orElse(List.of());
            List<String> allowedEthics = node.child("allowed_ethics")
                    .map(ClausewitzNode::bareValues).orElse(List.of());
            List<String> forbiddenEthics = node.child("forbidden_ethics")
                    .map(ClausewitzNode::bareValues).orElse(List.of());

            // Parse icon path override (e.g. icon = "gfx/interface/icons/traits/trait_primitive.dds")
            String iconPath = node.childValue("icon").orElse(null);

            traits.add(new SpeciesTrait(id, cost, allowedArchetypes, allowedSpeciesClasses,
                    allowedPlanetClasses, opposites, true, randomized, dlcRequirement, tags,
                    allowedOrigins, forbiddenOrigins, allowedCivics, forbiddenCivics,
                    allowedEthics, forbiddenEthics, iconPath));
        }

        log.info("Extracted {} creation-eligible species traits", traits.size());
        return traits;
    }

    /**
     * Extract icon paths for ALL species traits, including initial=no traits (void dweller,
     * clone soldier, unplugged, etc.) that are excluded from the creation pool.
     * Maps traitId → explicit icon path (only traits with a custom icon= field).
     */
    public Map<String, String> extractIconPaths(ClausewitzNode root) {
        Map<String, String> map = new HashMap<>();
        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;
            if (node.child("allowed_archetypes").isEmpty()) continue;
            if (node.child("cost").isEmpty()) continue;

            String iconPath = node.childValue("icon").orElse(null);
            if (iconPath != null) {
                map.put(node.key(), iconPath);
            }
        }
        return map;
    }

    /**
     * Extract costs for ALL species traits, including initial=no traits (malleable_genes,
     * necrophage, perfected_genes, etc.) that are excluded from the creation pool.
     * Maps traitId → cost value (only traits that have a cost field).
     */
    public Map<String, Integer> extractCosts(ClausewitzNode root) {
        Map<String, Integer> map = new HashMap<>();
        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;
            if (node.child("allowed_archetypes").isEmpty()) continue;
            var costNode = node.child("cost").orElse(null);
            if (costNode == null) continue;
            map.put(node.key(), parseCost(costNode));
        }
        return map;
    }

    /**
     * Extract opposites for ALL species traits, including initial=no traits (e.g.
     * trait_pathogenic_genes, granted by origin_synthetic_fertility) that are excluded from the
     * creation pool but still need their conflict list available when they're stubbed in as an
     * origin/civic-enforced trait.
     */
    public Map<String, List<String>> extractAllTraitOpposites(ClausewitzNode root) {
        Map<String, List<String>> map = new HashMap<>();
        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;
            if (node.child("allowed_archetypes").isEmpty()) continue;
            if (node.child("cost").isEmpty()) continue;

            List<String> opposites = mergeOpposites(
                    node.child("opposites").map(this::parseOpposites).orElse(List.of()),
                    node.child("species_potential_add").orElse(null));
            if (!opposites.isEmpty()) {
                map.put(node.key(), opposites);
            }
        }
        return map;
    }

    private int parseCost(ClausewitzNode costNode) {
        if (costNode.isLeaf()) {
            // cost = 2
            double d = Double.parseDouble(costNode.value());
            if (Math.abs(d - Math.rint(d)) > 1e-9) {
                log.warn("parseCost() truncating fractional trait cost {} -> {}", d, (int) d);
            }
            return (int) d;
        } else if (costNode.isBlock()) {
            // cost = { base = 3 ... }
            return costNode.childInt("base", 0);
        }
        return 0;
    }

    private List<String> parseOpposites(ClausewitzNode oppositeNode) {
        // Opposites can be bare quoted strings or bare values
        // e.g., opposites = { "trait_slow_breeders" "trait_fertile" }
        // The parser strips quotes, so these appear as bare values
        return oppositeNode.bareValues();
    }

    /**
     * Combines a trait's declared `opposites` list with any traits it excludes via
     * `species_potential_add = { NOT = { has_trait = X } } }` (e.g. trait_cyborg_loyalty_circuits
     * requires NOT having trait_hive_mind). Only direct NOT children of species_potential_add are
     * read -- a NOT nested inside an OR/AND combinator has different logical meaning and isn't a
     * hard exclusion, so it's deliberately not treated as one here.
     */
    private List<String> mergeOpposites(List<String> declaredOpposites, ClausewitzNode potentialAdd) {
        if (potentialAdd == null) return declaredOpposites;
        List<String> forbidden = potentialAdd.children("NOT").stream()
                .flatMap(notNode -> notNode.children("has_trait").stream())
                .map(ClausewitzNode::value)
                .filter(Objects::nonNull)
                .toList();
        if (forbidden.isEmpty()) return declaredOpposites;

        var merged = new ArrayList<>(declaredOpposites);
        for (var traitId : forbidden) {
            if (!merged.contains(traitId)) merged.add(traitId);
        }
        return List.copyOf(merged);
    }
}
