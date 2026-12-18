package com.stellaris.bsgenerator.tools;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.engine.CompatibilityFilterService;
import com.stellaris.bsgenerator.engine.RequirementEvaluator;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.model.requirement.Requirement;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.parser.LocalizationService;
import com.stellaris.bsgenerator.parser.cache.GameDataManager;
import com.stellaris.bsgenerator.parser.cache.ParsedDataCache;
import com.stellaris.bsgenerator.parser.config.ParserProperties;
import com.stellaris.bsgenerator.parser.loader.GameFileService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * NOT a test of behaviour: a tool for the mandatory wiki cross-check (see CLAUDE.md and
 * scripts/wiki-crosscheck). Writes what the app extracts from the installed game, with display
 * names, to {@code $WIKI_DUMP_DIR/app_dump.json}. Runs only when that environment variable is set.
 * <pre>WIKI_DUMP_DIR=/some/dir ./gradlew :backend:test --tests "*WikiCrossCheckDumpTool"</pre>
 */
@EnabledIf("enabled")
class WikiCrossCheckDumpTool {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    @TempDir
    static Path tempDir;

    static boolean enabled() {
        String dir = System.getenv("WIKI_DUMP_DIR");
        return dir != null && !dir.isBlank() && Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    private static Map<String, Object> block(RequirementBlock b) {
        var out = new LinkedHashMap<String, Object>();
        if (b == null) return out;
        b.categories().forEach((cat, reqs) -> out.put(cat.name(), reqs(reqs)));
        if (!b.crossCategoryOrs().isEmpty()) {
            var ors = new ArrayList<Object>();
            b.crossCategoryOrs().forEach(group -> {
                var g = new LinkedHashMap<String, Object>();
                group.forEach((cat, reqs) -> g.put(cat.name(), reqs(reqs)));
                ors.add(g);
            });
            out.put("CROSS_OR", ors);
        }
        return out;
    }

    private static List<Object> reqs(List<Requirement> reqs) {
        var list = new ArrayList<Object>();
        for (var r : reqs) {
            switch (r) {
                case Requirement.Value v -> list.add(Map.of("req", v.value()));
                case Requirement.Not n -> list.add(Map.of("not", n.value()));
                case Requirement.Nor n -> list.add(Map.of("nor", n.values()));
                case Requirement.Or o -> list.add(Map.of("or", o.values()));
            }
        }
        return list;
    }

    @Test
    void dump() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        var settings = new SettingsService(props);
        var loc = new LocalizationService(props, settings);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var data = new GameDataManager(settings, new GameFileService(props, settings), new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(), loc);
        data.loadGameData(true);
        new CompatibilityFilterService(data, new RequirementEvaluator(), settings); // same wiring as the app

        var root = new LinkedHashMap<String, Object>();
        root.put("gameVersion", String.valueOf(data.getGameVersion()));

        var names = new LinkedHashMap<String, String>();
        var origins = new ArrayList<Object>();
        for (var o : data.getOrigins()) {
            var m = new LinkedHashMap<String, Object>();
            m.put("id", o.id());
            m.put("name", loc.getDisplayName(o.id()));
            m.put("weight", o.randomWeight());
            m.put("extraCivicSlots", o.extraCivicSlots());
            m.put("dlc", o.dlcRequirement() == null ? List.of() : new ArrayList<>(o.dlcRequirement().names()));
            m.put("enforcedTraits", o.enforcedTraitIds());
            m.put("potential", block(o.potential()));
            m.put("possible", block(o.possible()));
            origins.add(m);
        }
        root.put("origins", origins);

        var civics = new ArrayList<Object>();
        for (var c : data.getCivics()) {
            var m = new LinkedHashMap<String, Object>();
            m.put("id", c.id());
            m.put("name", loc.getDisplayName(c.id()));
            m.put("weight", c.randomWeight());
            m.put("dlc", c.dlcRequirement() == null ? List.of() : new ArrayList<>(c.dlcRequirement().names()));
            m.put("enforcedTraits", c.enforcedTraitIds());
            m.put("potential", block(c.potential()));
            m.put("possible", block(c.possible()));
            civics.add(m);
        }
        root.put("civics", civics);

        var traits = new ArrayList<Object>();
        for (var t : data.getSpeciesTraits()) {
            var m = new LinkedHashMap<String, Object>();
            m.put("id", t.id());
            m.put("name", loc.getDisplayName(t.id()));
            m.put("cost", t.cost());
            m.put("opposites", t.opposites());
            m.put("archetypes", t.allowedArchetypes());
            m.put("randomized", t.randomized());
            m.put("dlc", t.dlcRequirement() == null ? List.of() : new ArrayList<>(t.dlcRequirement().names()));
            m.put("allowedOrigins", t.allowedOrigins());
            m.put("forbiddenOrigins", t.forbiddenOrigins());
            m.put("allowedCivics", t.allowedCivics());
            m.put("forbiddenCivics", t.forbiddenCivics());
            m.put("allowedEthics", t.allowedEthics());
            m.put("forbiddenEthics", t.forbiddenEthics());
            traits.add(m);
        }
        root.put("speciesTraits", traits);

        var rulers = new ArrayList<Object>();
        for (var t : data.getStartingRulerTraits()) {
            var m = new LinkedHashMap<String, Object>();
            m.put("id", t.id());
            m.put("name", loc.getDisplayName(t.id()));
            m.put("classes", t.leaderClasses());
            m.put("cost", t.cost());
            m.put("opposites", t.opposites());
            m.put("allowedEthics", t.allowedEthics());
            m.put("forbiddenEthics", t.forbiddenEthics());
            m.put("allowedOrigins", t.allowedOrigins());
            m.put("forbiddenOrigins", t.forbiddenOrigins());
            m.put("allowedCivics", t.allowedCivics());
            m.put("forbiddenCivics", t.forbiddenCivics());
            rulers.add(m);
        }
        root.put("rulerTraits", rulers);

        var ethics = new LinkedHashMap<String, String>();
        data.getEthics().forEach(e -> ethics.put(e.id(), loc.getDisplayName(e.id())));
        root.put("ethicNames", ethics);
        var auths = new LinkedHashMap<String, String>();
        data.getAuthorities().forEach(a -> auths.put(a.id(), loc.getDisplayName(a.id())));
        root.put("authorityNames", auths);

        Path out = Path.of(System.getenv("WIKI_DUMP_DIR")).resolve("app_dump.json");
        Files.createDirectories(out.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(), root);
        System.out.println("WIKI DUMP written: " + out + " origins=" + origins.size() + " civics=" + civics.size()
                + " traits=" + traits.size() + " rulerTraits=" + rulers.size());
    }
}
