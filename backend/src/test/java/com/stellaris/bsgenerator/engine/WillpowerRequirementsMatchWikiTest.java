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
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Requirements of the Willpower civics and origins as documented on the official Stellaris wiki
 * (stellaris.paradoxwikis.com/Civics and /Origin, verified for 4.6), checked in both directions through
 * the same filtering the generator uses.
 */
@EnabledIf("gameFilesExist")
class WillpowerRequirementsMatchWikiTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    /** civic -> the ethic axis whose fanatic (or absolute) form it needs, per the wiki. */
    private static final Map<String, String> REQUIRED_ETHIC = Map.of(
            "civic_megacity_architects", "materialist",
            "civic_open_stars_sovereignty", "xenophile",
            "civic_path_of_the_self", "spiritualist",
            "civic_social_concord", "pacifist",
            "civic_warmongers", "militarist");

    @TempDir
    static Path tempDir;

    private static CompatibilityFilterService filter;

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        var settingsService = new SettingsService(props);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        var data = new GameDataManager(settingsService, new GameFileService(props, settingsService),
                new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(),
                new LocalizationService(props, settingsService));
        data.loadGameData(true);
        filter = new CompatibilityFilterService(data, new RequirementEvaluator(), settingsService);
    }

    private static EmpireState state(String authority, Set<String> ethics, Set<String> civics, String origin, boolean nomadic) {
        var s = EmpireState.empty()
                .withEthics(ethics)
                .withAuthority(authority)
                .withSpeciesArchetype("BIOLOGICAL")
                .withSpeciesClass("MAM")
                .withNomadic(nomadic)
                .withCivics(civics);
        return origin == null ? s : s.withOrigin(origin);
    }

    private static boolean civicAvailable(String civic, EmpireState state) {
        return filter.getCompatibleCivics(state).stream().anyMatch(c -> c.id().equals(civic));
    }

    private static boolean originAvailable(String origin, EmpireState state) {
        return filter.getCompatibleOrigins(state).stream().anyMatch(o -> o.id().equals(origin));
    }

    private static Set<String> fanatic(String axis) { return Set.of("ethic_fanatic_" + axis, "ethic_egalitarian"); }

    @Test
    void eachCivicNeedsItsFanaticOrAbsoluteEthic() {
        for (var e : REQUIRED_ETHIC.entrySet()) {
            String civic = e.getKey(), axis = e.getValue();
            // an other-axis ethic that does not clash: egalitarian, or authoritarian for the egalitarian-less case
            assertTrue(civicAvailable(civic, state("auth_oligarchic", fanatic(axis), Set.of(), null, false)), civic + " with fanatic " + axis);
            assertTrue(civicAvailable(civic, state("auth_oligarchic", Set.of("ethic_absolute_" + axis), Set.of(), null, false)), civic + " with absolute " + axis);
            assertFalse(civicAvailable(civic, state("auth_oligarchic", Set.of("ethic_" + axis, "ethic_egalitarian", "ethic_xenophobe"), Set.of(), null, false)),
                    civic + " must not work with a regular " + axis);
            assertFalse(civicAvailable(civic, state("auth_oligarchic", Set.of("ethic_fanatic_authoritarian"), Set.of(), null, false)),
                    civic + " must not work without " + axis);
        }
    }

    @Test
    void regularVersionsAreForNonCorporateAndCorporateVersionsForCorporateAuthority() {
        for (var e : REQUIRED_ETHIC.entrySet()) {
            String civic = e.getKey(), corporate = switch (civic) {
                case "civic_open_stars_sovereignty" -> "civic_corporate_open_stars_sovereignty";
                default -> civic + "_corporate";
            };
            var ethics = fanatic(e.getValue());
            assertTrue(civicAvailable(civic, state("auth_democratic", ethics, Set.of(), null, false)), civic);
            assertFalse(civicAvailable(corporate, state("auth_democratic", ethics, Set.of(), null, false)), corporate + " needs the corporate authority");
            assertFalse(civicAvailable(civic, state("auth_corporate", ethics, Set.of(), null, false)), civic + " is not for corporate empires");
            assertTrue(civicAvailable(corporate, state("auth_corporate", ethics, Set.of(), null, false)), corporate);
            // not for gestalt empires
            assertFalse(civicAvailable(civic, state("auth_hive_mind", Set.of("ethic_gestalt_consciousness"), Set.of(), null, false)), civic + " in a hive mind");
        }
    }

    @Test
    void megacityArchitectsExclusions() {
        var ethics = fanatic("materialist");
        var civic = "civic_megacity_architects";
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of("civic_agrarian_idyll"), null, false)));
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of("civic_environmentalist"), null, false)));
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of(), null, true)), "not for nomads");
        // and from the other side: Agrarian Idyll / Environmentalist list Megacity Architects as incompatible
        assertFalse(civicAvailable("civic_agrarian_idyll", state("auth_oligarchic", ethics, Set.of(civic), null, false)), "line: civic_agrarian_idyll @ assertFalse(civicAvailable('civic_agrarian_idyll', state('au");
        assertFalse(civicAvailable("civic_environmentalist", state("auth_oligarchic", ethics, Set.of(civic), null, false)), "line: civic_environmentalist @ assertFalse(civicAvailable('civic_environmentalist', state('");
    }

    @Test
    void warmongersExclusions() {
        var ethics = fanatic("militarist");
        var civic = "civic_warmongers";
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of("civic_tankbound"), null, false)));
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of("civic_selective_kinship"), null, false)));
        assertFalse(civicAvailable(civic, state("auth_oligarchic", ethics, Set.of(), "origin_necrophage", false)), "excluded by Necrophage");
        assertFalse(civicAvailable("civic_tankbound", state("auth_oligarchic", ethics, Set.of(civic), null, false)), "line: civic_tankbound @ assertFalse(civicAvailable('civic_tankbound', state('auth_ol");
        assertFalse(civicAvailable("civic_selective_kinship", state("auth_oligarchic", ethics, Set.of(civic), null, false)), "line: civic_selective_kinship @ assertFalse(civicAvailable('civic_selective_kinship', state(");
    }

    /** Wiki cross-check 2026-12-18: the game declares these as NOT = { value = A value = B ... } and only the first used to count. */
    @Test
    void multiValueNotExclusionsAreAllHonoured() {
        var ethics = Set.of("ethic_fanatic_authoritarian", "ethic_egalitarian");
        for (String other : Set.of("civic_warrior_culture", "civic_shared_burden", "civic_slaver_guilds",
                "civic_corporate_hedonism", "civic_dystopian_society")) {
            assertFalse(civicAvailable("civic_pleasure_seekers", state("auth_oligarchic", ethics, Set.of(other), null, false)),
                    "Pleasure Seekers must be excluded by " + other);
        }
        assertFalse(civicAvailable("civic_shared_burden", state("auth_oligarchic", fanatic("egalitarian"), Set.of("civic_pleasure_seekers"), null, false)),
                "Shared Burden vs Pleasure Seekers (wiki lists both directions)");
        assertFalse(civicAvailable("civic_technocracy", state("auth_oligarchic", fanatic("materialist"), Set.of("civic_shared_burden"), null, false)),
                "Technocracy vs Shared Burden");
    }

    @Test
    void openStarsSovereigntyIsExcludedByFearOfTheDark() {
        var ethics = fanatic("xenophile");
        assertTrue(civicAvailable("civic_open_stars_sovereignty", state("auth_oligarchic", ethics, Set.of(), "origin_default", false)));
        assertFalse(civicAvailable("civic_open_stars_sovereignty", state("auth_oligarchic", ethics, Set.of(), "origin_fear_of_the_dark", false)));
    }

    @Test
    void goldenGenerationNeedsIndividualistNonMachineSettledEmpire() {
        var normal = state("auth_oligarchic", fanatic("militarist"), Set.of(), null, false);
        assertTrue(originAvailable("origin_golden_generation", normal));
        assertFalse(originAvailable("origin_golden_generation", normal.withNomadic(true)), "not for nomads");
        assertFalse(originAvailable("origin_golden_generation", normal.withSpeciesArchetype("MACHINE")), "not for machine founder species");
        assertFalse(originAvailable("origin_golden_generation",
                state("auth_hive_mind", Set.of("ethic_gestalt_consciousness"), Set.of(), null, false)), "not for gestalt consciousness");
    }

    @Test
    void lostMakersNeedsMachineIntelligenceAndExcludesTheThreeMachineCivics() {
        var gestalt = Set.of("ethic_gestalt_consciousness");
        var machine = state("auth_machine_intelligence", gestalt, Set.of("civic_machine_builder"), null, false).withSpeciesArchetype("MACHINE");
        assertTrue(originAvailable("origin_lost_makers", machine));
        for (String civic : Set.of("civic_machine_servitor", "civic_machine_assimilator", "civic_machine_terminator")) {
            assertFalse(originAvailable("origin_lost_makers", machine.withCivics(Set.of(civic))), "excluded by " + civic);
        }
        assertFalse(originAvailable("origin_lost_makers", machine.withNomadic(true)), "not for nomads");
        assertFalse(originAvailable("origin_lost_makers", state("auth_hive_mind", gestalt, Set.of(), null, false)), "machine intelligence only");
        assertFalse(originAvailable("origin_lost_makers", state("auth_oligarchic", fanatic("militarist"), Set.of(), null, false)));
    }

    @Test
    void lostMakersRefusesTheThreeMachineCivicsFromTheCivicSideToo() {
        // The restriction exists only on the origin; once Lost Makers is chosen the civic list must honour it
        var gestalt = Set.of("ethic_gestalt_consciousness");
        var withOrigin = state("auth_machine_intelligence", gestalt, Set.of(), "origin_lost_makers", false).withSpeciesArchetype("MACHINE");
        for (String civic : Set.of("civic_machine_servitor", "civic_machine_assimilator", "civic_machine_terminator")) {
            assertFalse(civicAvailable(civic, withOrigin), civic + " must not be offered to Lost Makers");
        }
        assertTrue(civicAvailable("civic_machine_builder", withOrigin) || civicAvailable("civic_machine_introspective", withOrigin),
                "other machine civics stay available");
    }

    @Test
    void greatMosaicHasNoRestrictions() {
        assertTrue(originAvailable("origin_great_mosaic", state("auth_oligarchic", fanatic("militarist"), Set.of(), null, false)));
        assertTrue(originAvailable("origin_great_mosaic", state("auth_oligarchic", fanatic("militarist"), Set.of(), null, true)), "nomads too");
        assertTrue(originAvailable("origin_great_mosaic",
                state("auth_hive_mind", Set.of("ethic_gestalt_consciousness"), Set.of(), null, false)), "gestalt too");
        assertTrue(originAvailable("origin_great_mosaic", state("auth_corporate", fanatic("materialist"), Set.of(), null, false)));
    }
}
