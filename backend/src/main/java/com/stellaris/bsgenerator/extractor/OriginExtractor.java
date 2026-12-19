package com.stellaris.bsgenerator.extractor;

import com.stellaris.bsgenerator.dlc.DlcCatalog;
import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.dlc.DlcRequirementParser;
import com.stellaris.bsgenerator.model.Origin;
import com.stellaris.bsgenerator.model.SecondarySpeciesConfig;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
public class OriginExtractor {

    /** Origins a player never picks at empire creation: outcomes of the Legendary Leader story. */
    static final java.util.Set<String> STORY_ONLY_ORIGINS = java.util.Set.of(
            "origin_legendary_leader_death",
            "origin_legendary_leader_imperial",
            "origin_legendary_leader_dictatorial");

    public List<Origin> extract(ClausewitzNode root) {
        return extract(root, DlcCatalog.fallback());
    }

    public List<Origin> extract(ClausewitzNode root, DlcCatalog catalog) {
        List<Origin> origins = new ArrayList<>();

        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;

            // Only process origins (is_origin = yes)
            if (!node.childBool("is_origin", false)) continue;

            String id = node.key();

            // Filter non-playable origins: playable = { always = no }
            var playableNode = node.child("playable").orElse(null);
            if (playableNode != null && playableNode.childBool("always", true) == false) {
                log.debug("Skipping non-playable origin: {}", id);
                continue;
            }

            // Filter AI/event-only origins: potential = { always = no }
            var potentialCheckNode = node.child("potential").orElse(null);
            if (potentialCheckNode != null && potentialCheckNode.childBool("always", true) == false) {
                log.debug("Skipping potential=always-no origin: {}", id);
                continue;
            }

            // random_weight only steers the game's AI/random-empire generation; a base of 0 does NOT make an
            // origin unselectable (Payback, Scion, Overtuned and others are weight 0 but player-selectable).
            // Only the story outcome variants of Legendary Leader are kept out of the pool.
            int randomWeight = node.child("random_weight")
                    .map(rw -> rw.childInt("base", 1))
                    .orElse(1);
            if (STORY_ONLY_ORIGINS.contains(id)) {
                log.debug("Skipping story-only origin: {}", id);
                continue;
            }
            if (randomWeight == 0) {
                log.debug("Including zero-weight but selectable origin: {}", id);
            }

            RequirementBlock potential = node.child("potential")
                    .map(RequirementBlockParser::parse)
                    .orElse(null);

            RequirementBlock possible = node.child("possible")
                    .map(RequirementBlockParser::parse)
                    .orElse(null);

            DlcExpr dlcRequirement = DlcRequirementParser.parse(playableNode, catalog);

            SecondarySpeciesConfig secondarySpecies = parseSecondarySpecies(node);

            // Parse origin-level enforced species traits: traits = { trait = X }
            List<String> enforcedTraitIds = node.child("traits")
                    .map(traitsNode -> traitsNode.children("trait").stream()
                            .map(ClausewitzNode::value)
                            .filter(Objects::nonNull)
                            .toList())
                    .orElse(List.of());

            // Parse icon path (e.g. "gfx/interface/icons/origins/origins_default.dds")
            String iconPath = node.childValue("icon").orElse(null);

            // Parse habitability preference (e.g. pc_ocean, pc_habitat)
            String habitabilityPreference = node.childValue("habitability_preference").orElse(null);

            // Parse shipset constraints from possible.graphical_culture:
            // OR { value = x } -> whitelist (requiredShipsetIds)
            // NOR { value = x } -> blacklist (excludedShipsetIds)
            var gcNode = node.child("possible").flatMap(p -> p.child("graphical_culture"));
            List<String> requiredShipsetIds = gcNode
                    .flatMap(gc -> gc.child("OR"))
                    .map(or -> or.children("value").stream()
                            .map(ClausewitzNode::value)
                            .filter(Objects::nonNull)
                            .toList())
                    .orElse(List.of());
            List<String> excludedShipsetIds = gcNode
                    .flatMap(gc -> gc.child("NOR"))
                    .map(nor -> nor.children("value").stream()
                            .map(ClausewitzNode::value)
                            .filter(Objects::nonNull)
                            .toList())
                    .orElse(List.of());

            // Parse nomadic display-name override: an origin may declare multiple
            // swap_type = { name = "..." trigger = { is_nomadic = yes ... } } blocks
            // (e.g. origin_default has separate variants per species trait); take the
            // first one whose trigger requires is_nomadic = yes and that names a key.
            String nomadicNameKey = node.children("swap_type").stream()
                    .filter(swap -> swap.child("trigger")
                            .flatMap(t -> t.childValue("is_nomadic"))
                            .filter("yes"::equals)
                            .isPresent())
                    .flatMap(swap -> swap.childValue("name").stream())
                    .findFirst()
                    .orElse(null);

            // Civic slots: the origin's own modifier block (Great Mosaic starts with 3 slots instead of 2)
            int extraCivicSlots = node.child("modifier")
                    .map(m -> m.childInt("country_government_civic_points_add", 0))
                    .orElse(0);

            origins.add(new Origin(id, potential, possible, dlcRequirement, randomWeight, secondarySpecies, enforcedTraitIds, iconPath, habitabilityPreference, requiredShipsetIds, excludedShipsetIds, nomadicNameKey, extraCivicSlots,
                    TraitBudgetParser.parse(node)));
        }

        log.info("Extracted {} playable origins", origins.size());
        return origins;
    }

    static SecondarySpeciesConfig parseSecondarySpecies(ClausewitzNode node) {
        return node.child("has_secondary_species").map(ssNode -> {
            String title = ssNode.childValue("title").orElse(null);
            List<String> traitIds = ssNode.child("traits")
                    .map(traitsNode -> traitsNode.children("trait").stream()
                            .map(ClausewitzNode::value)
                            .filter(v -> v != null)
                            .toList())
                    .orElse(List.of());
            return new SecondarySpeciesConfig(title, traitIds);
        }).orElse(null);
    }
}
