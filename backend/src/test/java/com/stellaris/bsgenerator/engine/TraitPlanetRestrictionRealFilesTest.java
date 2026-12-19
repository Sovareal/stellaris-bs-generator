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
 * Traits that restrict the homeworld (Aquatic: Ocean, Terraphobic: Ark and Habitat) are only offered when a
 * possible homeworld stays, and no reroll runs out of planet classes. Real 4.6 game files.
 */
@EnabledIf("gameFilesExist")
class TraitPlanetRestrictionRealFilesTest {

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
        long seed = Long.parseLong(System.getenv().getOrDefault("TRAIT_PLANET_SEED", "20261219"));
        generator.seed(seed);
        rerollService.seed(seed + 1);
    }

    private static boolean restrictionHolds(GeneratedEmpire e) {
        // fixed homeworlds (Life-Seeded, Remnants, Red Giant, ...) and arks override the classes of ordinary traits
        if (e.nomadic() || EmpireGeneratorService.fixedHomeworldOf(e.origin()) != null) return true;
        Set<String> restriction = null;
        for (var t : e.speciesTraits()) {
            if (t.allowedPlanetClasses().isEmpty()) continue;
            if (restriction == null) restriction = new HashSet<>(t.allowedPlanetClasses());
            else restriction.retainAll(t.allowedPlanetClasses());
        }
        return restriction == null || restriction.contains(e.homeworld().id());
    }

    @Test
    void restrictedTraitsAlwaysLeaveAPossibleHomeworld() {
        int n = Integer.parseInt(System.getenv().getOrDefault("TRAIT_PLANET_N", "5000"));
        var problems = new TreeMap<String, Integer>();
        int withRestriction = 0;
        int terraphobic = 0;
        for (int i = 0; i < n; i++) {
            var e = generator.generate();
            var session = new GenerationSession(e);
            for (int k = 0; k < 8; k++) {
                try {
                    session.setEmpire(rerollService.addOneTrait(session));
                } catch (GenerationException | IllegalStateException done) {
                    break;
                } catch (RuntimeException ex) {
                    problems.merge("addOneTrait " + ex.getMessage(), 1, Integer::sum);
                    break;
                }
                var now = session.getEmpire();
                if (!restrictionHolds(now)) problems.merge("trait restriction vs homeworld " + now.homeworld().id() + " " + now.origin().id(), 1, Integer::sum);
            }
            var filled = session.getEmpire();
            if (filled.speciesTraits().stream().anyMatch(t -> !t.allowedPlanetClasses().isEmpty())) withRestriction++;
            if (filled.speciesTraits().stream().anyMatch(t -> t.id().equals("trait_terraphobic"))) {
                terraphobic++;
                // only possible on an ark, a habitat, or origins whose fixed homeworld is one of them
                if (!Set.of("pc_ark", "pc_habitat").contains(filled.homeworld().id())) {
                    problems.merge("terraphobic on " + filled.homeworld().id(), 1, Integer::sum);
                }
            }
            if (i % 2 == 0) {
                for (var cat : List.of(RerollCategory.CIVIC1, RerollCategory.CIVIC2, RerollCategory.ORIGIN, RerollCategory.AUTHORITY, RerollCategory.HOMEWORLD, RerollCategory.NOMADIC)) {
                    try {
                        var after = rerollService.reroll(new GenerationSession(filled), cat);
                        if (!restrictionHolds(after)) problems.merge("after " + cat + " homeworld " + after.homeworld().id(), 1, Integer::sum);
                    } catch (GenerationException ex) {
                        if (ex.getMessage().startsWith("No habitable planet classes")) problems.merge("reroll " + cat + " " + ex.getMessage(), 1, Integer::sum);
                    } catch (IllegalArgumentException | IllegalStateException ignored) {
                        // no alternative: fine
                    }
                }
            }
        }
        System.out.println("TRAIT PLANETS: n=" + n + " empires with a restricting trait=" + withRestriction + " terraphobic=" + terraphobic + " problems=" + problems);
        assertTrue(problems.isEmpty(), "trait planet restrictions broken: " + problems);
        assertTrue(withRestriction > 0, "no restricting trait was ever rolled");
    }
}
