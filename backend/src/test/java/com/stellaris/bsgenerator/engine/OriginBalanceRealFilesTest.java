package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.parser.LocalizationService;
import com.stellaris.bsgenerator.parser.cache.GameDataManager;
import com.stellaris.bsgenerator.parser.cache.ParsedDataCache;
import com.stellaris.bsgenerator.parser.config.ParserProperties;
import com.stellaris.bsgenerator.parser.loader.GameFileService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Every origin must be generated at least 1 percent of the time (user requirement 2026-12-19), also with DLCs switched off. */
@EnabledIf("gameFilesExist")
class OriginBalanceRealFilesTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";
    private static final double MIN_PERCENT = 1.0;

    @TempDir
    static Path tempDir;

    private static SettingsService settings;
    private static GameDataManager data;
    private static EmpireGeneratorService generator;

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        settings = new SettingsService(props);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        data = new GameDataManager(settings, new GameFileService(props, settings), new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(),
                new LocalizationService(props, settings));
        data.loadGameData(true);
        var evaluator = new RequirementEvaluator();
        generator = new EmpireGeneratorService(new CompatibilityFilterService(data, evaluator, settings), evaluator);
    }

    private static Map<String, Integer> distribution(int n, long seed) {
        generator.seed(seed);
        var counts = new TreeMap<String, Integer>();
        for (int i = 0; i < n; i++) counts.merge(generator.generate().origin().id(), 1, Integer::sum);
        return counts;
    }

    private static void assertEveryOriginAtLeast(Map<String, Integer> counts, int n, Set<String> expectedIds) {
        var low = new ArrayList<String>();
        for (String id : expectedIds) {
            double pct = 100.0 * counts.getOrDefault(id, 0) / n;
            if (pct < MIN_PERCENT) low.add(String.format("%s %.2f%%", id, pct));
        }
        assertTrue(low.isEmpty(), "origins generated less than " + MIN_PERCENT + "%: " + low);
    }

    @Test
    void everyOriginIsGeneratedAtLeastOnePercent() throws IOException {
        settings.save(new SettingsService.Settings(GAME_PATH, Set.of()));
        int n = 60000;
        var counts = distribution(n, 20261219);
        var all = new HashSet<String>();
        data.getOrigins().forEach(o -> all.add(o.id()));
        assertEveryOriginAtLeast(counts, n, all);
        var fit = generator.originFit();
        System.out.println("ORIGIN BALANCE: origins=" + all.size() + " min=" + String.format("%.2f", counts.values().stream().mapToInt(Integer::intValue).min().orElse(0) * 100.0 / n)
                + "% max=" + String.format("%.2f", counts.values().stream().mapToInt(Integer::intValue).max().orElse(0) * 100.0 / n) + "%");
        assertTrue(fit.availability().values().stream().allMatch(a -> a > 0.011), "every origin must be available in more than 1.1 percent of configurations");
    }

    @Test
    void stillBalancedWhenSeveralDlcsAreSwitchedOff() throws IOException {
        settings.save(new SettingsService.Settings(GAME_PATH, Set.of("Willpower", "Nomads", "Federations", "Megacorp", "Infernals Species Pack")));
        try {
            int n = 40000;
            var counts = distribution(n, 7);
            var pool = new HashSet<String>();
            for (var o : data.getOrigins()) {
                if (o.dlcRequirement() == null || o.dlcRequirement().isAvailable(Set.of("Willpower", "Nomads", "Federations", "Megacorp", "Infernals Species Pack"))) {
                    pool.add(o.id());
                }
            }
            assertTrue(counts.keySet().stream().noneMatch(id -> !pool.contains(id)), "origins of switched-off DLCs must not appear");
            assertEveryOriginAtLeast(counts, n, counts.keySet());
            assertTrue(pool.size() <= counts.size() + 3, "the balanced pool follows the DLC settings");
        } finally {
            settings.save(new SettingsService.Settings(GAME_PATH, Set.of()));
        }
    }
}
