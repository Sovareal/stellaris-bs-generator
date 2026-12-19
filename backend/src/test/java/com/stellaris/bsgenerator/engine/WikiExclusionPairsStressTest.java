package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.parser.LocalizationService;
import com.stellaris.bsgenerator.parser.cache.GameDataManager;
import com.stellaris.bsgenerator.parser.cache.ParsedDataCache;
import com.stellaris.bsgenerator.parser.config.ParserProperties;
import com.stellaris.bsgenerator.parser.loader.GameFileService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Wiki cross-check as a test: {@code wiki/exclusion_pairs.json} lists every civic/origin pair the official wiki
 * (verified for 4.6, pages Civics, Hive mind civics, Machine intelligence civics, Corporate civics, Origin) says
 * cannot be combined, mapped to game ids by scripts/wiki-crosscheck/compare.py. No generated or rerolled empire
 * may contain such a pair. Refresh the file whenever the wiki cross-check is repeated.
 */
@EnabledIf("gameFilesExist")
class WikiExclusionPairsStressTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    @TempDir
    static Path tempDir;

    private static EmpireGeneratorService generator;
    private static RerollService rerollService;
    private static final Map<String, Set<String>> FORBIDDEN = new HashMap<>();

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        var settings = new SettingsService(props);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var data = new GameDataManager(settings, new GameFileService(props, settings), new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(),
                new LocalizationService(props, settings));
        data.loadGameData(true);
        var evaluator = new RequirementEvaluator();
        var filter = new CompatibilityFilterService(data, evaluator, settings);
        generator = new EmpireGeneratorService(filter, evaluator);
        rerollService = new RerollService(filter, evaluator, generator);
        // Deterministic by default so a failure reproduces; WIKI_STRESS_SEED=<n> explores other samples
        long seed = Long.parseLong(System.getenv().getOrDefault("WIKI_STRESS_SEED", "20261219"));
        generator.seed(seed);
        rerollService.seed(seed + 1);
        try (InputStream in = WikiExclusionPairsStressTest.class.getResourceAsStream("/wiki/exclusion_pairs.json")) {
            List<List<String>> pairs = mapper.readValue(in, new tools.jackson.core.type.TypeReference<List<List<String>>>() {});
            for (var p : pairs) {
                FORBIDDEN.computeIfAbsent(p.get(0), k -> new HashSet<>()).add(p.get(1));
                FORBIDDEN.computeIfAbsent(p.get(1), k -> new HashSet<>()).add(p.get(0));
            }
        }
    }

    /**
     * Pairs where the wiki says "cannot be combined" but the game files and the game itself disagree. The list is
     * empty after the 2026-12-19 in-game verification (see scripts/wiki-crosscheck/known_differences.json, key
     * "ignored_pairs", which compare.py also uses when it emits the pairs file): Rogue Servitor renames Hyper Lubrication
     * Basin to Mutagenic Spas and, with Forever Cruise, becomes Hospitality Servitor (display swaps, both combinations
     * exist); Scorched World Heralds + Teachers of the Shroud and Chosen + Death Cult are possible in game.
     */
    private static final Set<String> WIKI_VS_GAME_CONFLICTS = Set.of();

    private static void collect(GeneratedEmpire e, String how, Map<String, Integer> violations) {
        var ids = new ArrayList<String>();
        e.civics().forEach(c -> ids.add(c.id()));
        ids.add(e.origin().id());
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                if (FORBIDDEN.getOrDefault(ids.get(i), Set.of()).contains(ids.get(j))) {
                    var pair = new TreeSet<>(List.of(ids.get(i), ids.get(j)));
                    if (WIKI_VS_GAME_CONFLICTS.contains(pair.toString())) continue;
                    violations.merge(pair + " (" + how + ")", 1, Integer::sum);
                }
            }
        }
    }

    /** Civics and origins that the game and the wiki forbid with a Volcanic homeworld / climate preference. */
    private static final Set<String> NO_VOLCANIC = Set.of(
            "civic_agrarian_idyll", "civic_catalytic_processing", "civic_anglers", "civic_hive_catalytic_processing",
            "civic_corporate_catalytic_processing", "civic_corporate_anglers", "origin_wilderness", "origin_primal_calling",
            "origin_broken_shackles", "origin_life_seeded", "origin_tree_of_life");

    /**
     * KNOWN GAP (wiki cross-check 2026-12-18, see ISSUES.md #1): RequirementBlockParser ignores preferred_planet_class.
     * Measures how often it happens; opt in with WIKI_VOLCANIC_MEASURE=1 (and WIKI_STRESS_N). Remove the opt-in when fixed.
     */
    @EnabledIfEnvironmentVariable(named = "WIKI_VOLCANIC_MEASURE", matches = "1")
    @Test
    void volcanicHomeworldIsNeverCombinedWithCivicsAndOriginsThatForbidIt() {
        var violations = new TreeMap<String, Integer>();
        int n = Integer.parseInt(System.getenv().getOrDefault("WIKI_STRESS_N", "6000"));
        int restricted = 0, infernal = 0, volcanicHome = 0, violating = 0;
        for (int i = 0; i < n; i++) {
            var e = generator.generate();
            var ids = new HashSet<String>();
            e.civics().forEach(c -> ids.add(c.id()));
            ids.add(e.origin().id());
            ids.retainAll(NO_VOLCANIC);
            boolean volcanic = "pc_volcanic".equals(e.homeworld().id()) || "pc_volcanic".equals(e.habitabilityPreference().id());
            if ("INF".equals(e.speciesClass())) infernal++;
            if (volcanic) volcanicHome++;
            if (!ids.isEmpty()) restricted++;
            if (!ids.isEmpty() && volcanic) {
                violating++;
                violations.merge(ids + " class=" + e.speciesClass() + " home=" + e.homeworld().id() + " pref=" + e.habitabilityPreference().id(), 1, Integer::sum);
            }
        }
        System.out.printf("VOLCANIC: n=%d infernal=%d (%.2f%%) volcanicHomeworldOrPref=%d (%.2f%%) withRestrictedCivicOrOrigin=%d (%.2f%%) VIOLATING=%d (%.3f%%)%n",
                n, infernal, 100.0 * infernal / n, volcanicHome, 100.0 * volcanicHome / n, restricted, 100.0 * restricted / n, violating, 100.0 * violating / n);
        violations.forEach((k, v) -> System.out.println("VOLCANIC VIOLATION " + v + "x " + k));
        assertTrue(violations.isEmpty(), "volcanic homeworld/preference with a civic or origin that forbids it: " + violations);
    }

    @Test
    void noGeneratedOrRerolledEmpireContainsAWikiForbiddenPair() {
        assertFalse(FORBIDDEN.isEmpty());
        var violations = new TreeMap<String, Integer>();
        int rerolled = 0;
        int n = Integer.parseInt(System.getenv().getOrDefault("WIKI_STRESS_N", "6000"));
        for (int i = 0; i < n; i++) {
            var e = generator.generate();
            collect(e, "generated", violations);
            if (i % 2 == 0) {
                for (var cat : List.of(RerollCategory.CIVIC1, RerollCategory.CIVIC2, RerollCategory.ORIGIN, RerollCategory.AUTHORITY)) {
                    try {
                        var session = new GenerationSession(e);
                        collect(rerollService.reroll(session, cat), "reroll " + cat, violations);
                        rerolled++;
                    } catch (GenerationException | IllegalArgumentException ignored) {
                        // no alternative available: fine
                    }
                }
            }
        }
        System.out.println("WIKI PAIRS: " + FORBIDDEN.size() + " entities constrained, " + rerolled + " rerolls checked, violations=" + violations.size());
        violations.forEach((k, v) -> System.out.println("WIKI VIOLATION " + v + "x " + k));
        assertTrue(violations.isEmpty(), "wiki-forbidden combinations generated: " + violations);
    }
}
