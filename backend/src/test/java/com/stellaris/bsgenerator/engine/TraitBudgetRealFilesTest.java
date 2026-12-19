package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.model.SpeciesArchetype;
import com.stellaris.bsgenerator.model.SpeciesTrait;
import com.stellaris.bsgenerator.model.TraitBudgetBonus;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Origins and civics that grant species trait points and picks (Overtuned, Evolutionary Predators, Natural Design)
 * change the budget of the founder species. Mechanists and Shroud-Forged grant theirs to robot pops only.
 * Checked against the real 4.6 game files, including trait adding and rerolls.
 */
@EnabledIf("gameFilesExist")
class TraitBudgetRealFilesTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    @TempDir
    static Path tempDir;

    private static GameDataManager data;
    private static EmpireGeneratorService generator;
    private static RerollService rerollService;
    private static RequirementEvaluator evaluator;

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        var settingsService = new SettingsService(props);
        var gameFileService = new GameFileService(props, settingsService);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        data = new GameDataManager(settingsService, gameFileService, new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(),
                new LocalizationService(props, settingsService));
        data.loadGameData(true);
        evaluator = new RequirementEvaluator();
        var filter = new CompatibilityFilterService(data, evaluator, settingsService);
        generator = new EmpireGeneratorService(filter, evaluator);
        rerollService = new RerollService(filter, evaluator, generator);
        long seed = Long.parseLong(System.getenv().getOrDefault("TRAIT_BUDGET_SEED", "20261219"));
        generator.seed(seed);
        rerollService.seed(seed + 1);
    }

    private static com.stellaris.bsgenerator.model.Origin origin(String id) {
        return data.getOrigins().stream().filter(o -> o.id().equals(id)).findFirst().orElseThrow();
    }

    private static Civic civic(String id) {
        return data.getCivics().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private static TraitBudgetBonus bonus(int points, int picks) {
        return new TraitBudgetBonus(points, picks);
    }

    @Test
    void bonusesAreReadFromTheGameFiles() {
        assertEquals(Map.of("BIOLOGICAL", bonus(2, 1)), origin("origin_overtuned").traitBonuses());
        assertEquals(Map.of("BIOLOGICAL", bonus(0, 1)), origin("origin_evolutionary_predators").traitBonuses());
        assertEquals(Map.of("BIOLOGICAL", bonus(2, 2)), civic("civic_natural_design").traitBonuses());
        assertEquals(Map.of("BIOLOGICAL", bonus(2, 2)), civic("civic_hive_natural_design").traitBonuses());
        // robot pops only
        assertEquals(Map.of("ROBOT", bonus(1, 1)), origin("origin_shroud_forged").traitBonuses());
        assertEquals(Map.of("ROBOT", bonus(2, 1)), origin("origin_mechanists").traitBonuses());
        assertTrue(origin("origin_default").traitBonuses().isEmpty());
    }

    @Test
    void lithoidSharesTheBiologicalBudget() {
        var lithoid = data.getSpeciesArchetypes().stream().filter(a -> a.id().equals("LITHOID")).findFirst().orElseThrow();
        assertEquals("BIOLOGICAL", lithoid.budgetParent());
        var boosted = TraitBudget.apply(lithoid, origin("origin_overtuned"), List.of());
        assertEquals(lithoid.traitPoints() + 2, boosted.traitPoints());
        assertEquals(lithoid.maxTraits() + 1, boosted.maxTraits());
    }

    private static int expectedPoints(SpeciesArchetype base, GeneratedEmpire e) {
        return TraitBudget.apply(base, e.origin(), e.civics()).traitPoints();
    }

    /** Budget, picks and trait list stay consistent for generated empires and after every kind of reroll. */
    @Test
    void budgetFollowsOriginAndCivicsThroughGenerationAndRerolls() {
        int n = Integer.parseInt(System.getenv().getOrDefault("TRAIT_BUDGET_N", "6000"));
        var seen = new TreeMap<String, Integer>();
        var problems = new TreeMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            var e = generator.generate();
            check(e, "generated", seen, problems);
            if (i % 3 != 0) continue;
            for (var cat : List.of(RerollCategory.CIVIC1, RerollCategory.CIVIC2, RerollCategory.ORIGIN, RerollCategory.AUTHORITY)) {
                try {
                    check(rerollService.reroll(new GenerationSession(e), cat), "reroll " + cat, seen, problems);
                } catch (GenerationException | IllegalArgumentException | IllegalStateException ignored) {
                    // no alternative: fine
                }
            }
            // fill every pick the empire has, the picks cap must hold
            var session = new GenerationSession(e);
            for (int k = 0; k < 9; k++) {
                try {
                    session.setEmpire(rerollService.addOneTrait(session));
                } catch (GenerationException | IllegalArgumentException | IllegalStateException done) {
                    break;
                }
            }
            check(session.getEmpire(), "filled", seen, problems);
        }
        System.out.println("TRAIT BUDGET: n=" + n + " bonus cases seen=" + seen + " problems=" + problems);
        assertTrue(problems.isEmpty(), "inconsistent trait budget: " + problems);
        assertTrue(seen.keySet().stream().anyMatch(k -> k.contains("origin_overtuned")), "Overtuned never generated");
        assertTrue(seen.keySet().stream().anyMatch(k -> k.contains("civic_natural_design")), "Natural Design never generated");
    }

    private static void check(GeneratedEmpire e, String how, Map<String, Integer> seen, Map<String, Integer> problems) {
        var base = data.getSpeciesArchetypes().stream().filter(a -> a.id().equals(e.speciesArchetype().id())).findFirst().orElseThrow();
        var effective = TraitBudget.apply(base, e.origin(), e.civics());
        int expectedPicks = effective.maxTraits();
        int expectedPoints = effective.traitPoints();
        var key = new ArrayList<String>();
        if (!e.origin().traitBonuses().isEmpty()) key.add(e.origin().id());
        e.civics().stream().filter(c -> !c.traitBonuses().isEmpty()).forEach(c -> key.add(c.id()));
        if (!key.isEmpty()) seen.merge(e.speciesArchetype().id() + " " + key + " -> " + expectedPoints + "/" + expectedPicks, 1, Integer::sum);

        if (e.traitPointsBudget() != expectedPoints) problems.merge(how + " budget " + e.traitPointsBudget() + " != " + expectedPoints, 1, Integer::sum);
        if (e.speciesArchetype().traitPoints() != expectedPoints) problems.merge(how + " archetype points", 1, Integer::sum);
        if (e.speciesArchetype().maxTraits() != expectedPicks) problems.merge(how + " archetype picks " + e.speciesArchetype().maxTraits() + " != " + expectedPicks, 1, Integer::sum);
        var enforced = new HashSet<>(generator.collectEnforcedTraitIds(e.origin(), e.civics()));
        long counted = e.speciesTraits().stream().filter(t -> !enforced.contains(t.id()) || t.cost() != 0).count();
        if (counted > expectedPicks) problems.merge(how + " " + counted + " traits for " + expectedPicks + " picks", 1, Integer::sum);
    }

    @Test
    void robotPopBonusesDoNotChangeTheFounderSpecies() {
        for (int i = 0; i < 4000; i++) {
            var e = generator.generate();
            if (!e.origin().id().equals("origin_shroud_forged") && !e.origin().id().equals("origin_mechanists")) continue;
            if (e.civics().stream().anyMatch(c -> !c.traitBonuses().isEmpty())) continue; // Natural Design adds its own
            var base = data.getSpeciesArchetypes().stream().filter(a -> a.id().equals(e.speciesArchetype().id())).findFirst().orElseThrow();
            assertEquals(base.traitPoints(), e.traitPointsBudget(), e.origin().id());
            assertEquals(base.maxTraits(), e.speciesArchetype().maxTraits(), e.origin().id());
        }
    }

    @Test
    void rerollingAwayFromABonusTrimsTraitsToTheSmallerBudget() {
        // Natural Design gives +2 points and +2 picks; when it goes, the empire may not keep more than the base
        int checked = 0;
        for (int i = 0; i < 20000 && checked < 25; i++) {
            var e = generator.generate();
            if (e.civics().stream().noneMatch(c -> c.id().equals("civic_natural_design"))) continue;
            var session = new GenerationSession(e);
            for (int k = 0; k < 7; k++) {
                try { session.setEmpire(rerollService.addOneTrait(session)); } catch (GenerationException | IllegalStateException done) { break; }
            }
            var rolled = session.getEmpire();
            int idx = rolled.civics().stream().map(Civic::id).toList().indexOf("civic_natural_design");
            var cat = idx == 0 ? RerollCategory.CIVIC1 : RerollCategory.CIVIC2;
            for (int attempt = 0; attempt < 12; attempt++) {
                GeneratedEmpire after;
                try {
                    after = rerollService.reroll(new GenerationSession(rolled), cat);
                } catch (GenerationException ex) {
                    // Known and unrelated to the budget (ISSUES.md: Terraphobic on a planet empire leaves no homeworld class)
                    assertTrue(ex.getMessage().startsWith("No habitable planet classes"), ex.getMessage());
                    break;
                }
                var base = data.getSpeciesArchetypes().stream().filter(a -> a.id().equals(after.speciesArchetype().id())).findFirst().orElseThrow();
                var effective = TraitBudget.apply(base, after.origin(), after.civics());
                assertEquals(effective.traitPoints(), after.traitPointsBudget());
                int randoms = (int) after.speciesTraits().size();
                assertTrue(randoms <= effective.maxTraits() + 2, "traits " + randoms + " vs picks " + effective.maxTraits());
                if (after.civics().stream().noneMatch(c -> c.id().equals("civic_natural_design"))) {
                    int cost = after.speciesTraits().stream().mapToInt(SpeciesTrait::cost).sum();
                    assertTrue(cost <= effective.traitPoints() || after.speciesTraits().stream().allMatch(t -> generator.collectEnforcedTraitIds(after.origin(), after.civics()).contains(t.id())),
                            "cost " + cost + " over budget " + effective.traitPoints() + " origin=" + after.origin().id() + " civics=" + after.civics().stream().map(Civic::id).toList()
                                    + " traits=" + after.speciesTraits().stream().map(t -> t.id() + ":" + t.cost()).toList()
                                    + " before=" + rolled.speciesTraits().stream().map(t -> t.id() + ":" + t.cost()).toList() + " beforeOrigin=" + rolled.origin().id());
                    checked++;
                    break;
                }
            }
        }
        assertTrue(checked > 0, "no Natural Design empire was rerolled away");
    }
}
