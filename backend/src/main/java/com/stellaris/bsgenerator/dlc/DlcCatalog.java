package com.stellaris.bsgenerator.dlc;

import com.stellaris.bsgenerator.config.DlcRegistry;
import com.stellaris.bsgenerator.config.DlcRegistry.DlcInfo;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
import com.stellaris.bsgenerator.parser.ast.ClausewitzParser;
import com.stellaris.bsgenerator.parser.loader.ScriptedVariableLoader;
import com.stellaris.bsgenerator.parser.token.Tokenizer;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Everything the app knows about DLCs, derived from the game installation so a new DLC needs no
 * code change:
 * <ul>
 *   <li>{@code dlc/*}{@code /*.dlc}: the {@code name} is the string used by {@code host_has_dlc},
 *       {@code category} groups it in the settings UI.</li>
 *   <li>{@code common/scripted_triggers}: DLC triggers such as {@code has_force_of_will_dlc} are
 *       one-liners over {@code host_has_dlc} (possibly nested, OR/AND/NOT).</li>
 * </ul>
 * Loading never throws. If the game's data cannot be read the hardcoded {@link DlcRegistry}
 * fallback is used, and any DLC name or trigger the catalog has never heard of is handled
 * gracefully ({@link #has} accepts any name, unknown triggers are not DLC gates).
 */
@Slf4j
public final class DlcCatalog {

    private static final Pattern NAME = Pattern.compile("(?m)^\\s*name\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern CATEGORY = Pattern.compile("(?m)^\\s*category\\s*=\\s*\"?([A-Za-z_]+)\"?");

    /** DLCs in game order (folder order), by name. */
    private final Map<String, DlcInfo> dlcs = new LinkedHashMap<>();
    /** Scripted trigger name to its definition body. */
    private final Map<String, ClausewitzNode> triggerDefs = new HashMap<>();
    /** Trigger name to a fixed DLC (fallback table only). */
    private final Map<String, String> fixedTriggers = new HashMap<>();
    private final Map<String, DlcExpr> resolved = new HashMap<>();
    private final Set<String> resolving = new HashSet<>();
    /** Every DLC name that some entity is gated on; these always appear in settings. */
    private final Set<String> referenced = ConcurrentHashMap.newKeySet();

    private DlcCatalog() {}

    /** The hardcoded catalog, used when no game files are available (and by unit tests). */
    public static DlcCatalog fallback() {
        var c = new DlcCatalog();
        c.useFallback();
        return c;
    }

    /** Builds the catalog from a game installation. Never throws. */
    public static DlcCatalog load(Path gameRoot) {
        var c = new DlcCatalog();
        try {
            c.readDlcFiles(gameRoot.resolve("dlc"));
        } catch (Exception e) {
            log.warn("Could not read DLC definitions from {}: {}", gameRoot.resolve("dlc"), e.getMessage());
        }
        try {
            c.readScriptedTriggers(gameRoot.resolve("common"));
        } catch (Exception e) {
            log.warn("Could not read scripted triggers: {}", e.getMessage());
        }
        if (c.dlcs.isEmpty()) {
            log.warn("No DLC definitions found in the game files, using the built-in DLC list");
            c.useFallback();
        }
        log.info("DLC catalog: {} DLCs, {} scripted triggers", c.dlcs.size(), c.triggerDefs.size() + c.fixedTriggers.size());
        return c;
    }

    private void useFallback() {
        DlcRegistry.FALLBACK_DLCS.forEach(d -> dlcs.putIfAbsent(d.name(), d));
        fixedTriggers.putAll(DlcRegistry.FALLBACK_TRIGGERS);
    }

    private void readDlcFiles(Path dlcDir) throws IOException {
        if (!Files.isDirectory(dlcDir)) return;
        List<Path> folders;
        try (Stream<Path> s = Files.list(dlcDir)) {
            folders = s.filter(Files::isDirectory).sorted().toList();
        }
        for (Path folder : folders) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".dlc")).sorted().toList()) {
                    String text = Files.readString(f, StandardCharsets.UTF_8);
                    var name = NAME.matcher(text);
                    if (!name.find()) continue;
                    var category = CATEGORY.matcher(text);
                    String label = DlcRegistry.categoryLabel(category.find() ? category.group(1) : null);
                    dlcs.putIfAbsent(name.group(1), new DlcInfo(name.group(1), label));
                }
            } catch (Exception e) {
                log.warn("Skipping unreadable DLC folder {}: {}", folder.getFileName(), e.getMessage());
            }
        }
    }

    private void readScriptedTriggers(Path common) throws IOException {
        Path dir = common.resolve("scripted_triggers");
        if (!Files.isDirectory(dir)) return;
        Map<String, String> globalVars = ScriptedVariableLoader.loadFromDirectory(common.resolve("scripted_variables"));
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.toString().endsWith(".txt")).sorted().toList();
        }
        for (Path file : files) {
            try {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
                var root = ClausewitzParser.parse(Tokenizer.tokenize(text), lenientVariables(globalVars));
                for (var node : root.children()) {
                    if (node.key() != null && node.isBlock()) {
                        triggerDefs.put(node.key(), node);
                    }
                }
            } catch (Exception e) {
                // Best effort: a trigger file we cannot read only means its triggers are not DLC gates.
                log.warn("Skipping scripted trigger file {}: {}", file.getFileName(), e.getMessage());
            }
        }
    }

    /** Variables of trigger files are irrelevant to DLC checks, so an undefined one must not fail the file. */
    private static Map<String, String> lenientVariables(Map<String, String> globalVars) {
        return new HashMap<>(globalVars) {
            @Override public String get(Object key) {
                String v = super.get(key);
                return v != null ? v : "0";
            }
        };
    }

    /** A check for the DLC with this exact game name. Any name is accepted, known or not. */
    public DlcExpr has(String rawName) {
        String name = rawName.strip();
        if (name.length() > 1 && name.startsWith("\"") && name.endsWith("\"")) {
            name = name.substring(1, name.length() - 1);
        }
        referenced.add(name);
        return new DlcExpr.Has(name);
    }

    /** The definition body of a scripted trigger, or null if the game has none with this name. */
    public ClausewitzNode triggerDefinition(String name) {
        return triggerDefs.get(name);
    }

    /** The DLC formula a scripted trigger stands for, or null if it is not a DLC trigger. */
    public DlcExpr trigger(String name) {
        if (resolved.containsKey(name)) return resolved.get(name);
        DlcExpr expr = null;
        String fixed = fixedTriggers.get(name);
        if (fixed != null) {
            expr = has(fixed);
        } else {
            var def = triggerDefs.get(name);
            if (def != null && resolving.add(name)) {
                try {
                    expr = DlcRequirementParser.parse(def, this);
                } finally {
                    resolving.remove(name);
                }
            }
        }
        resolved.put(name, expr);
        return expr;
    }

    /**
     * DLCs to show in settings: every expansion, story pack and species pack, plus any content pack
     * or unknown DLC that some entity is actually gated on. Grouped by category, game order within.
     */
    public List<DlcInfo> settingsList() {
        var result = new ArrayList<DlcInfo>();
        for (var d : dlcs.values()) {
            if (!d.category().equals(DlcRegistry.CONTENT_PACK) || referenced.contains(d.name())) result.add(d);
        }
        for (String name : referenced) {
            if (!dlcs.containsKey(name)) result.add(new DlcInfo(name, DlcRegistry.OTHER));
        }
        result.sort((a, b) -> Integer.compare(categoryRank(a.category()), categoryRank(b.category())));
        return List.copyOf(result);
    }

    private static int categoryRank(String category) {
        int i = DlcRegistry.CATEGORY_ORDER.indexOf(category);
        return i < 0 ? DlcRegistry.CATEGORY_ORDER.size() : i;
    }

    /** True if the game lists this DLC (as opposed to a name only seen in a gate). */
    public boolean isKnown(String name) {
        return dlcs.containsKey(name);
    }
}
