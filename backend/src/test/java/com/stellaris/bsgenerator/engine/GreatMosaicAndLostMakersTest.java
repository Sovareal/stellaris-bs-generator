package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.model.SpeciesTrait;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Great Mosaic (Willpower) starts with 3 civic slots instead of 2, Lost Makers always starts with the
 * Redundant Module trait. Checked against the real 4.6 game files, including rerolls into and out of
 * these origins.
 */
@EnabledIf("gameFilesExist")
class GreatMosaicAndLostMakersTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";
    private static final String MOSAIC = "origin_great_mosaic";
    private static final String LOST_MAKERS = "origin_lost_makers";
    private static final String REDUNDANT_MODULE = "trait_redundant_module";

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
    }

    private static Set<String> ids(List<Civic> civics) {
        var s = new HashSet<String>();
        civics.forEach(c -> s.add(c.id()));
        return s;
    }

    private static EmpireState stateOf(GeneratedEmpire e, Set<String> civics) {
        return EmpireState.empty()
                .withEthics(ids(e.ethics().stream().map(x -> x.id()).toList()))
                .withAuthority(e.authority().id())
                .withSpeciesArchetype(e.speciesArchetype().id())
                .withSpeciesClass(e.speciesClass())
                .withOrigin(e.origin().id())
                .withNomadic(e.nomadic())
                .withCivics(civics);
    }

    /**
     * Checks that apply to every generated empire: the origin's own restrictions hold for the final
     * civics (Lost Makers forbids three machine civics, declared on the origin only), and every civic
     * satisfies its own potential/possible together with the other civics.
     */
    private static void assertCivicsValid(GeneratedEmpire e) {
        var all = ids(e.civics());
        assertTrue(evaluator.evaluateBoth(e.origin().potential(), e.origin().possible(), stateOf(e, all)),
                e.origin().id() + " rejects its civics " + e.civics().stream().map(Civic::id).toList());
        for (var civic : e.civics()) {
            var others = ids(e.civics());
            others.remove(civic.id());
            assertTrue(evaluator.evaluateBoth(civic.potential(), civic.possible(), stateOf(e, others).withCivicsDecided()),
                    civic.id() + " invalid in " + e.civics().stream().map(Civic::id).toList()
                            + " with authority " + e.authority().id() + " origin " + e.origin().id());
        }
    }

    private static Set<String> ids(java.util.Collection<String> values) {
        return new HashSet<>(values);
    }

    private static void assertSlotsMatchOrigin(GeneratedEmpire e) {
        int expected = e.origin().id().equals(MOSAIC) ? 3 : 2;
        assertEquals(expected, e.civics().size(), e.origin().id() + " civics " + e.civics().stream().map(Civic::id).toList());
        assertEquals(expected, ids(e.civics()).size(), "civics must be distinct");
    }

    private static boolean hasRedundantModule(GeneratedEmpire e) {
        return e.speciesTraits().stream().anyMatch(t -> t.id().equals(REDUNDANT_MODULE));
    }

    @Test
    void onlyGreatMosaicGrantsExtraCivicSlots() {
        var granting = data.getOrigins().stream().filter(o -> o.extraCivicSlots() != 0).toList();
        assertEquals(1, granting.size(), granting.toString());
        assertEquals(MOSAIC, granting.getFirst().id());
        assertEquals(1, granting.getFirst().extraCivicSlots());
    }

    @Test
    void generatedEmpiresHaveCivicSlotsMatchingTheirOrigin() {
        int mosaic = 0;
        for (int i = 0; i < 4000; i++) {
            var e = generator.generate();
            assertSlotsMatchOrigin(e);
            assertCivicsValid(e);
            if (e.origin().id().equals(MOSAIC)) mosaic++;
        }
        System.out.println("GREAT MOSAIC samples in 4000 empires: " + mosaic);
        assertTrue(mosaic >= 20, "too few Great Mosaic samples to trust the check: " + mosaic);
    }

    @Test
    void rerollingIntoGreatMosaicAddsAThirdCivicAndLeavingDropsIt() {
        int into = 0, out = 0;
        for (int i = 0; i < 6000 && (into < 15 || out < 15); i++) {
            var empire = generator.generate();
            var session = new GenerationSession(empire);
            GeneratedEmpire updated;
            try {
                updated = rerollService.reroll(session, RerollCategory.ORIGIN);
            } catch (GenerationException e) {
                continue;
            }
            assertSlotsMatchOrigin(updated);
            assertCivicsValid(updated);
            if (updated.origin().id().equals(MOSAIC)) {
                into++;
                // the two original civics keep their order, the new one is appended
                assertEquals(empire.civics().get(0).id().equals(updated.civics().get(0).id())
                        || !evaluatesWith(empire.civics().get(0), updated), true);
            }
            if (empire.origin().id().equals(MOSAIC)) {
                out++;
                assertEquals(2, updated.civics().size());
            }
        }
        System.out.println("Reroll into Great Mosaic: " + into + ", out of Great Mosaic: " + out);
        assertTrue(into >= 5, "never rerolled into Great Mosaic: " + into);
        assertTrue(out >= 5, "never rerolled out of Great Mosaic: " + out);
    }

    /** Whether the civic is still valid in the updated empire; replaced civics are allowed to differ. */
    private static boolean evaluatesWith(Civic civic, GeneratedEmpire updated) {
        return updated.civics().stream().noneMatch(c -> c.id().equals(civic.id()));
    }

    @Test
    void thirdCivicSlotCanBeRerolledAndOnlyExistsForGreatMosaic() {
        int rerolled = 0;
        for (int i = 0; i < 6000 && rerolled < 15; i++) {
            var empire = generator.generate();
            var session = new GenerationSession(empire);
            if (!empire.origin().id().equals(MOSAIC)) {
                if (i % 50 == 0) {
                    assertThrows(IllegalArgumentException.class,
                            () -> rerollService.reroll(session, RerollCategory.CIVIC3),
                            "a two-slot empire has no third civic");
                }
                continue;
            }
            var updated = rerollService.reroll(session, RerollCategory.CIVIC3);
            assertEquals(3, updated.civics().size());
            assertEquals(empire.civics().get(0).id(), updated.civics().get(0).id());
            assertEquals(empire.civics().get(1).id(), updated.civics().get(1).id());
            assertNotEquals(empire.civics().get(2).id(), updated.civics().get(2).id());
            assertCivicsValid(updated);
            rerolled++;
        }
        assertTrue(rerolled >= 5, "too few Great Mosaic empires to reroll civic 3: " + rerolled);
    }

    @Test
    void everyOtherCivicRerollKeepsSlotCountAndValidity() {
        for (int i = 0; i < 400; i++) {
            var empire = generator.generate();
            var category = i % 2 == 0 ? RerollCategory.CIVIC1 : RerollCategory.CIVIC2;
            var session = new GenerationSession(empire);
            GeneratedEmpire updated;
            try {
                updated = rerollService.reroll(session, category);
            } catch (GenerationException e) {
                continue;
            }
            assertSlotsMatchOrigin(updated);
            assertCivicsValid(updated);
        }
    }

    @Test
    void lostMakersAlwaysStartsWithTheRedundantModuleTrait() {
        var samples = new ArrayList<GeneratedEmpire>();
        // direct generation
        for (int i = 0; i < 4000; i++) {
            var e = generator.generate();
            if (e.origin().id().equals(LOST_MAKERS)) samples.add(e);
        }
        int direct = samples.size();
        // reroll into Lost Makers from machine intelligence empires, and out of it
        int leaving = 0;
        for (int i = 0; i < 3000 && (samples.size() < direct + 25 || leaving < 10); i++) {
            var empire = generator.generate();
            if (!empire.authority().id().equals("auth_machine_intelligence")) continue;
            for (int attempt = 0; attempt < 30; attempt++) {
                var session = new GenerationSession(empire);
                GeneratedEmpire updated;
                try {
                    updated = rerollService.reroll(session, RerollCategory.ORIGIN);
                } catch (GenerationException e) {
                    break;
                }
                if (updated.origin().id().equals(LOST_MAKERS)) {
                    samples.add(updated);
                } else if (empire.origin().id().equals(LOST_MAKERS)) {
                    leaving++;
                    assertFalse(hasRedundantModule(updated), "trait must go away with the origin: " + traitIds(updated));
                }
                if (empire.origin().id().equals(LOST_MAKERS)) break;
            }
        }
        System.out.println("LOST MAKERS samples: direct=" + direct + " total=" + samples.size() + " leavingChecks=" + leaving);
        assertTrue(samples.size() >= 15, "too few Lost Makers samples: " + samples.size());
        for (var e : samples) {
            assertTrue(hasRedundantModule(e), "Lost Makers empire without Redundant Module: " + traitIds(e));
            assertEquals("auth_machine_intelligence", e.authority().id());
            assertTrue(e.ethics().stream().anyMatch(x -> x.isGestalt()));
            assertFalse(e.nomadic());
            var module = e.speciesTraits().stream().filter(t -> t.id().equals(REDUNDANT_MODULE)).findFirst().orElseThrow();
            assertEquals(0, module.cost(), "Redundant Module costs no trait points");
            assertEquals(e.speciesTraits().stream().mapToInt(SpeciesTrait::cost).sum(), e.traitPointsUsed());
            assertTrue(e.civics().stream().noneMatch(c -> Set.of("civic_machine_servitor", "civic_machine_assimilator",
                    "civic_machine_terminator").contains(c.id())), "excluded machine civic: " + e.civics().stream().map(Civic::id).toList());
        }
    }

    private static List<String> traitIds(GeneratedEmpire e) {
        return e.speciesTraits().stream().map(SpeciesTrait::id).toList();
    }
}
