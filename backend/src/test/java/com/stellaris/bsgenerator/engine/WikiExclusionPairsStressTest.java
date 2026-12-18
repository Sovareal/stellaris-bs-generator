package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.parser.LocalizationService;
import com.stellaris.bsgenerator.parser.cache.GameDataManager;
import com.stellaris.bsgenerator.parser.cache.ParsedDataCache;
import com.stellaris.bsgenerator.parser.config.ParserProperties;
import com.stellaris.bsgenerator.parser.loader.GameFileService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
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
        try (InputStream in = WikiExclusionPairsStressTest.class.getResourceAsStream("/wiki/exclusion_pairs.json")) {
            List<List<String>> pairs = mapper.readValue(in, new tools.jackson.core.type.TypeReference<List<List<String>>>() {});
            for (var p : pairs) {
                FORBIDDEN.computeIfAbsent(p.get(0), k -> new HashSet<>()).add(p.get(1));
                FORBIDDEN.computeIfAbsent(p.get(1), k -> new HashSet<>()).add(p.get(0));
            }
        }
    }

    /**
     * Wiki says "cannot be combined", the 4.6.2 game files say otherwise (cross-check 2026-12-18). The game files stay
     * the authority; revisit when the wiki or the game changes. Report these to the user, do not silently pick a side.
     * <ul>
     *   <li>Hyper Lubrication Basin vs Rogue Servitor: the civic even has a servitor-specific effect variant.</li>
     *   <li>Forever Cruise vs Rogue Servitor: the servitor civic has a forever_cruise-specific name variant.</li>
     *   <li>Scorched World Heralds vs Teachers of the Shroud: neither side declares it in the game files.</li>
     *   <li>Chosen vs Death Cult: neither civic declares it in the game files (wiki lists it on both rows).</li>
     * </ul>
     */
    private static final Set<String> WIKI_VS_GAME_CONFLICTS = Set.of(
            "[civic_machine_servitor, civic_machine_toxic_baths]",
            "[civic_machine_servitor, origin_forever_cruise]",
            "[civic_scorched_earth, origin_shroudwalker_apprentice]",
            "[civic_chosen, civic_death_cult]");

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

    @Disabled("KNOWN GAP (wiki cross-check 2026-12-18, see ISSUES.md): RequirementBlockParser ignores preferred_planet_class, "
            + "so ~0.4% of empires with these civics/origins get a Volcanic homeworld. Enable when the gap is fixed.")
    @Test
    void volcanicHomeworldIsNeverCombinedWithCivicsAndOriginsThatForbidIt() {
        var violations = new TreeMap<String, Integer>();
        int checked = 0;
        for (int i = 0; i < 6000; i++) {
            var e = generator.generate();
            var ids = new HashSet<String>();
            e.civics().forEach(c -> ids.add(c.id()));
            ids.add(e.origin().id());
            ids.retainAll(NO_VOLCANIC);
            if (ids.isEmpty()) continue;
            checked++;
            if ("pc_volcanic".equals(e.homeworld().id()) || "pc_volcanic".equals(e.habitabilityPreference().id())) {
                violations.merge(ids + " home=" + e.homeworld().id() + " pref=" + e.habitabilityPreference().id(), 1, Integer::sum);
            }
        }
        System.out.println("VOLCANIC: restricted empires checked=" + checked + " violations=" + violations);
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
