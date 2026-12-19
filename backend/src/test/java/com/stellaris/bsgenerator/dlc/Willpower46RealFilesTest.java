package com.stellaris.bsgenerator.dlc;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.engine.CompatibilityFilterService;
import com.stellaris.bsgenerator.engine.EmpireGeneratorService;
import com.stellaris.bsgenerator.engine.GeneratedEmpire;
import com.stellaris.bsgenerator.engine.RequirementEvaluator;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.model.Origin;
import com.stellaris.bsgenerator.parser.LocalizationService;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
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
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks the Stellaris 4.6 / Willpower content and the self-updating DLC handling against the real
 * installed game. Skipped when the game is not installed.
 */
@EnabledIf("gameFilesExist")
class Willpower46RealFilesTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    private static final Set<String> WILLPOWER_CIVICS = Set.of(
            "civic_open_stars_sovereignty", "civic_path_of_the_self", "civic_megacity_architects",
            "civic_social_concord", "civic_warmongers",
            "civic_corporate_open_stars_sovereignty", "civic_path_of_the_self_corporate",
            "civic_megacity_architects_corporate", "civic_social_concord_corporate", "civic_warmongers_corporate");
    private static final Set<String> WILLPOWER_ORIGINS = Set.of(
            "origin_great_mosaic", "origin_golden_generation", "origin_lost_makers");

    @TempDir
    static Path tempDir;

    private static SettingsService settingsService;
    private static GameDataManager data;
    private static EmpireGeneratorService generator;
    private static DlcCatalog catalog;
    private static GameFileService files;

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        settingsService = new SettingsService(props);
        files = new GameFileService(props, settingsService);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        data = new GameDataManager(settingsService, files, new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(),
                new LocalizationService(props, settingsService));
        data.loadGameData(true);
        catalog = data.getDlcCatalog();
        var evaluator = new RequirementEvaluator();
        generator = new EmpireGeneratorService(new CompatibilityFilterService(data, evaluator, settingsService), evaluator);
    }

    private static void disable(Set<String> dlcs) throws IOException {
        settingsService.save(new SettingsService.Settings(GAME_PATH, dlcs));
    }

    private static Civic civic(String id) {
        return data.getCivics().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError("missing " + id));
    }

    private static Origin origin(String id) {
        return data.getOrigins().stream().filter(o -> o.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError("missing " + id));
    }

    @Test
    void willpowerContentIsExtractedAndGatedOnWillpower() {
        for (String id : WILLPOWER_CIVICS) {
            var gate = civic(id).dlcRequirement();
            assertNotNull(gate, id + " must be gated");
            assertEquals(Set.of("Willpower"), gate.names(), id);
            assertFalse(gate.isAvailable(Set.of("Willpower")), id);
            assertTrue(gate.isAvailable(Set.of("Megacorp")), id);
        }
        for (String id : WILLPOWER_ORIGINS) {
            var gate = origin(id).dlcRequirement();
            assertNotNull(gate, id + " must be gated");
            assertEquals(Set.of("Willpower"), gate.names(), id);
        }
        var crusader = data.getGraphicalCultures().stream().filter(g -> g.id().equals("crusader_01")).findFirst().orElseThrow();
        assertEquals(Set.of("Willpower"), crusader.dlcRequirement().names());
    }

    @Test
    void existingContentWithAlternativeDlcsUsesAnyOfSemantics() {
        var sharedBurden = civic("civic_shared_burden").dlcRequirement();
        assertEquals(Set.of("Megacorp", "Willpower"), sharedBurden.names());
        assertTrue(sharedBurden.isAvailable(Set.of("Megacorp")));
        assertTrue(sharedBurden.isAvailable(Set.of("Willpower")));
        assertFalse(sharedBurden.isAvailable(Set.of("Megacorp", "Willpower")));
        var dystopian = civic("civic_dystopian_society").dlcRequirement();
        assertEquals(Set.of("Galactic Paragons", "Willpower"), dystopian.names());
    }

    @Test
    void megacorpTriggerFormIsStillGated() {
        for (String id : List.of("civic_byzantine_bureaucracy", "civic_merchant_guilds", "civic_machine_astromining_drones")) {
            assertEquals(Set.of("Megacorp"), civic(id).dlcRequirement().names(), id);
        }
        assertTrue(data.getCivics().stream().noneMatch(c -> c.id().equals("civic_corporate_dominion")),
                "civic_corporate_dominion replaces Megacorp and must stay excluded");
    }

    @Test
    void traitGatesUseGameDlcNames() {
        var gated = data.getSpeciesTraits().stream().filter(t -> t.dlcRequirement() != null).toList();
        assertFalse(gated.isEmpty(), "some creation-eligible traits are DLC gated");
        for (var t : gated) {
            for (String name : t.dlcRequirement().names()) {
                assertTrue(catalog.isKnown(name), t.id() + " gated on unknown DLC " + name);
            }
        }
    }

    @Test
    void settingsListContainsNewDlcsFromTheGameFolder() {
        var names = catalog.settingsList().stream().map(d -> d.name()).toList();
        assertTrue(names.contains("Willpower"), names.toString());
        assertTrue(names.contains("Nomads"));
        assertTrue(names.contains("The Machine Age"));
        assertTrue(names.contains("Shadows of the Shroud"));
        assertTrue(names.contains("Vipra the Vapor Species Portrait"), "gated species class makes the portrait pack relevant");
        System.out.println("DLC SETTINGS LIST: " + names);
    }

    /**
     * Guard against the next DLC: every DLC name and trigger used in a playable/selectable/randomized
     * block of a loaded game directory must resolve through the catalog. Prints what it saw.
     */
    @Test
    void everyDlcCheckInLoadedGatesResolves() {
        var unresolved = new ArrayList<String>();
        var seenNames = new java.util.TreeSet<String>();
        Consumer<ClausewitzNode> visitRoot = root -> walk(root, node -> {
            String key = node.key();
            if (key == null) return;
            if ((key.equals("host_has_dlc") || key.equals("local_has_dlc") || key.equals("has_dlc")) && node.isLeaf()) {
                seenNames.add(node.value());
                if (!catalog.isKnown(node.value())) unresolved.add("DLC name not in game .dlc files: " + node.value());
            } else if (node.isLeaf() && "yes".equals(node.value()) && key.startsWith("has_") && key.endsWith("_dlc")
                    && catalog.trigger(key) == null) {
                unresolved.add("DLC trigger not resolvable: " + key);
            }
        });
        for (var root : List.of(files.getCivics(), files.getTraits(), files.getSpeciesClasses(), files.getGraphicalCultures())) {
            visitRoot.accept(root);
        }
        System.out.println("DLC NAMES SEEN IN GATES: " + seenNames);
        assertTrue(unresolved.isEmpty(), String.join("\n", new java.util.TreeSet<>(unresolved)));
    }

    private static void walk(ClausewitzNode node, Consumer<ClausewitzNode> visit) {
        visit.accept(node);
        for (var c : node.children()) walk(c, visit);
    }

    @Test
    void absoluteEthicsAreExtractedButNeverGenerated() throws IOException {
        disable(Set.of());
        assertEquals(8, data.getEthics().stream().filter(e -> e.absolute()).count());
        assertTrue(data.getEthics().stream().filter(e -> e.isGestalt()).noneMatch(e -> e.absolute()));
        for (int i = 0; i < 300; i++) {
            var empire = generator.generate();
            assertTrue(empire.ethics().stream().noneMatch(e -> e.absolute()), "absolute ethic generated: " + empire.ethics());
        }
    }

    @Test
    void withWillpowerDisabledNoWillpowerContentIsGenerated() throws IOException {
        disable(Set.of("Willpower"));
        try {
            for (int i = 0; i < 400; i++) {
                var e = generator.generate();
                assertTrue(e.civics().stream().noneMatch(c -> WILLPOWER_CIVICS.contains(c.id())), "civics " + ids(e));
                assertFalse(WILLPOWER_ORIGINS.contains(e.origin().id()), e.origin().id());
                assertNotEquals("crusader_01", e.shipset().id());
            }
        } finally {
            disable(Set.of());
        }
    }

    @Test
    void withEverythingEnabledGenerationNeverThrowsAndKeepsWillpowerRules() throws IOException {
        disable(Set.of());
        int lostMakers = 0, golden = 0, willpowerCivics = 0;
        var picks = new java.util.TreeMap<String, Integer>();
        for (int i = 0; i < 1500; i++) {
            GeneratedEmpire e = generator.generate();
            willpowerCivics += (int) e.civics().stream().filter(c -> WILLPOWER_CIVICS.contains(c.id())).count();
            e.civics().stream().filter(c -> WILLPOWER_CIVICS.contains(c.id())).forEach(c -> picks.merge(c.id(), 1, Integer::sum));
            if (WILLPOWER_ORIGINS.contains(e.origin().id())) picks.merge(e.origin().id(), 1, Integer::sum);
            if (e.origin().id().equals("origin_lost_makers")) {
                lostMakers++;
                assertEquals("auth_machine_intelligence", e.authority().id());
                assertTrue(e.ethics().stream().anyMatch(x -> x.isGestalt()));
            }
            if (e.origin().id().equals("origin_golden_generation")) {
                golden++;
                assertTrue(e.ethics().stream().noneMatch(x -> x.isGestalt()));
                assertNotEquals("MACHINE", e.speciesArchetype().id());
                assertFalse(e.nomadic());
            }
        }
        System.out.println("WILLPOWER GENERATION: lostMakers=" + lostMakers + " goldenGeneration=" + golden
                + " willpowerCivicPicks=" + willpowerCivics + " of 1500 empires; picks=" + picks);
        assertTrue(willpowerCivics > 0, "Willpower civics should be reachable");
    }

    private static List<String> ids(GeneratedEmpire e) {
        return e.civics().stream().map(Civic::id).toList();
    }
}
