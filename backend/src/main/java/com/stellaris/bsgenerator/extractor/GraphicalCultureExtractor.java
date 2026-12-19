package com.stellaris.bsgenerator.extractor;

import com.stellaris.bsgenerator.dlc.DlcCatalog;
import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.dlc.DlcRequirementParser;
import com.stellaris.bsgenerator.model.GraphicalCulture;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Extracts player-selectable graphical cultures (shipsets) from common/graphical_culture/.
 * Includes entries that either have no selectable block (base cultures) or
 * have a selectable block that isn't "always = no" (DLC cultures).
 * Excludes NPC-only entries (selectable = { always = no }) and city-set-only
 * cultures whose species classes have generate_shipset = no.
 */
@Slf4j
@Service
public class GraphicalCultureExtractor {

    /** Cultures that are city-set-only visual variants, not actual shipsets. */
    private static final Set<String> NON_SHIPSET_CULTURES = Set.of(
            "solarpunk_01", "wilderness_01", "nemesis_01"
    );

    public List<GraphicalCulture> extract(ClausewitzNode root) {
        return extract(root, DlcCatalog.fallback());
    }

    public List<GraphicalCulture> extract(ClausewitzNode root, DlcCatalog catalog) {
        List<GraphicalCulture> cultures = new ArrayList<>();

        for (var node : root.children()) {
            if (node.key() == null || !node.isBlock()) continue;

            // Skip city-set-only cultures (not real shipsets)
            if (NON_SHIPSET_CULTURES.contains(node.key())) continue;

            // Check selectable block
            var selectable = node.child("selectable");
            if (selectable.isPresent()) {
                // If selectable = { always = no }, skip (NPC-only)
                if (selectable.get().childBool("always", true) == false) {
                    continue;
                }
            }

            // Include: no selectable block (base cultures) or selectable with conditions
            DlcExpr dlc = DlcExpr.allOf(java.util.stream.Stream.of(
                            DlcRequirementParser.parse(selectable.orElse(null), catalog),
                            DlcRequirementParser.parse(node.child("randomized").orElse(null), catalog))
                    .filter(java.util.Objects::nonNull).toList());
            cultures.add(new GraphicalCulture(node.key(), dlc));
        }

        log.info("Extracted {} player-selectable graphical cultures", cultures.size());
        return cultures;
    }
}
