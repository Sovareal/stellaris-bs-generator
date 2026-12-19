package com.stellaris.bsgenerator.swap;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.dto.AuthorityDto;
import com.stellaris.bsgenerator.dto.CivicDto;
import com.stellaris.bsgenerator.extractor.*;
import com.stellaris.bsgenerator.model.Authority;
import com.stellaris.bsgenerator.model.Civic;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Display-name swaps verified in game by the user (2026-12-19) and read from the real 4.6.2 files. */
@EnabledIf("gameFilesExist")
class NameSwapRealFilesTest {

    private static final String GAME_PATH = "F:\\Games\\SteamLibrary\\steamapps\\common\\Stellaris";

    @TempDir
    static Path tempDir;

    private static GameDataManager data;
    private static LocalizationService loc;

    static boolean gameFilesExist() {
        return Files.isDirectory(Path.of(GAME_PATH, "common"));
    }

    @BeforeAll
    static void setUp() throws IOException {
        var props = new ParserProperties(GAME_PATH, tempDir.toString());
        var settings = new SettingsService(props);
        loc = new LocalizationService(props, settings);
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        data = new GameDataManager(settings, new GameFileService(props, settings), new ParsedDataCache(props, mapper),
                new EthicExtractor(), new AuthorityExtractor(), new CivicExtractor(), new OriginExtractor(),
                new SpeciesArchetypeExtractor(), new SpeciesTraitExtractor(), new PlanetClassExtractor(),
                new GraphicalCultureExtractor(), new StartingRulerTraitExtractor(), new SpeciesClassExtractor(), loc);
        data.loadGameData(true);
    }

    private static Civic civic(String id) {
        return data.getCivics().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private static CivicDto show(String id, Set<String> civics, String origin, String speciesClass, boolean nomadic) {
        var ids = new java.util.HashSet<>(civics);
        ids.add(id);
        return CivicDto.from(civic(id), new SwapContext(ids, origin, speciesClass, nomadic), loc,
                k -> data.getCivics().stream().anyMatch(c -> c.id().equals(k)));
    }

    @Test
    void rogueServitorTurnsHyperLubricationBasinIntoMutagenicSpas() {
        var alone = show("civic_machine_toxic_baths", Set.of(), "origin_default", "MACHINE", false);
        assertEquals("Hyper Lubrication Basin", alone.displayName());
        assertEquals("civic_machine_toxic_baths", alone.iconId());
        var withServitor = show("civic_machine_toxic_baths", Set.of("civic_machine_servitor"), "origin_default", "MACHINE", false);
        assertEquals("Mutagenic Spas", withServitor.displayName());
        assertEquals("civic_toxic_baths", withServitor.iconId(), "icon of the civic it turns into");
        assertEquals("civic_machine_toxic_baths", withServitor.id(), "the exported id stays the real one");
    }

    @Test
    void foreverCruiseTurnsRogueServitorIntoHospitalityServitor() {
        assertEquals("Rogue Servitor", show("civic_machine_servitor", Set.of(), "origin_default", "MACHINE", false).displayName());
        var hospitality = show("civic_machine_servitor", Set.of(), "origin_forever_cruise", "MACHINE", true);
        assertTrue(hospitality.displayName().startsWith("Hospitality"), hospitality.displayName());
        assertEquals("civic_machine_servitor", hospitality.iconId(), "not a civic of its own: keeps the real icon");
    }

    @Test
    void lithoidDevouringSwarmIsTerravore() {
        assertEquals("Devouring Swarm", show("civic_hive_devouring_swarm", Set.of(), "origin_default", "REP", false).displayName());
        assertEquals("Terravore", show("civic_hive_devouring_swarm", Set.of(), "origin_default", "LITHOID", false).displayName());
    }

    @Test
    void wildernessOriginRenamesHiveMindToMutualisticIntelligence() {
        Authority hive = data.getAuthorities().stream().filter(a -> a.id().equals("auth_hive_mind")).findFirst().orElseThrow();
        assertEquals("Hive Mind", AuthorityDto.from(hive, new SwapContext(Set.of(), "origin_default", "MAM", false), loc).displayName());
        assertEquals("Mutualistic Intelligence", AuthorityDto.from(hive, new SwapContext(Set.of(), "origin_wilderness", "MAM", false), loc).displayName());
    }

    @Test
    void swapsThatNeedInGameStateNeverApplyAtCreation() {
        // authorities swap on country flags set during play (cyborg paths, ascension) and must stay unchanged
        for (var a : data.getAuthorities()) {
            var shown = AuthorityDto.from(a, new SwapContext(Set.of(), "origin_default", "MAM", false), loc).displayName();
            assertEquals(loc.getDisplayName(a.id()), shown, a.id());
        }
    }

    @Test
    void aSwapNameWithoutLocalisationFallsBackToTheRealName() {
        // civic_hive_subspace_ephapse_fircon has no text in the game files: never show a raw key or null
        var c = civic("civic_hive_subspace_ephapse");
        assertNull(loc.getDisplayName("civic_hive_subspace_ephapse_fircon"));
        var forced = new Civic(c.id(), c.potential(), c.possible(), c.pickableAtStart(), c.randomWeight(), c.secondarySpecies(),
                c.enforcedTraitIds(), c.requiredShipsetIds(), c.excludedShipsetIds(), c.dlcRequirement(),
                java.util.List.of(new NameSwap("civic_hive_subspace_ephapse_fircon", new SwapCondition.Always())),
                c.traitBonuses());
        var shown = CivicDto.from(forced, SwapContext.EMPTY, loc, k -> true);
        assertEquals(loc.getDisplayName(c.id()), shown.displayName());
        assertEquals(c.id(), shown.iconId());
    }
}
