package com.stellaris.bsgenerator.dlc;

import com.stellaris.bsgenerator.config.DlcRegistry;
import com.stellaris.bsgenerator.extractor.CivicExtractor;
import com.stellaris.bsgenerator.extractor.GraphicalCultureExtractor;
import com.stellaris.bsgenerator.extractor.OriginExtractor;
import com.stellaris.bsgenerator.extractor.SpeciesClassExtractor;
import com.stellaris.bsgenerator.extractor.SpeciesTraitExtractor;
import com.stellaris.bsgenerator.parser.ast.ClausewitzNode;
import com.stellaris.bsgenerator.parser.ast.ClausewitzParser;
import com.stellaris.bsgenerator.parser.token.Tokenizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Builds a fake game installation so DLC handling is tested without the real game, including DLCs that do not exist yet. */
class DlcCatalogTest {

    @TempDir
    Path game;

    private void write(String relative, String content) throws IOException {
        Path p = game.resolve(relative);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    private static ClausewitzNode parse(String text) {
        return ClausewitzParser.parse(Tokenizer.tokenize(text), new HashMap<>());
    }

    private void fakeInstall() throws IOException {
        write("dlc/dlc014_utopia/dlc014.dlc", "name = \"Utopia\"\ncategory=\"expansion\"\n");
        write("dlc/dlc041_willpower/dlc041.dlc", "name = \"Willpower\"\ncategory = \"expansion\"\n");
        write("dlc/dlc042_vipra/dlc042.dlc", "name = \"Vipra the Vapor Species Portrait\"\ncategory = \"content_pack\"\n");
        write("dlc/dlc999_future/dlc999.dlc", "name = \"Future Frontiers\"\ncategory = \"mystery_kind\"\n");
        write("dlc/dlc998_unused_portraits/dlc998.dlc", "name = \"Unused Portrait Pack\"\ncategory = \"content_pack\"\n");
        write("common/scripted_variables/vars.txt", "@x = 1\n");
        write("common/scripted_triggers/dlc.txt", """
                has_force_of_will_dlc = {
                    optimize_memory
                    host_has_dlc = "Willpower"
                }
                has_vipra_dlc = { host_has_dlc = "Vipra the Vapor Species Portrait" }
                has_utopia_dlc = { host_has_dlc = "Utopia" }
                has_either = {
                    OR = {
                        has_utopia_dlc = yes
                        has_force_of_will_dlc = yes
                    }
                }
                has_not_utopia = { NOT = { host_has_dlc = "Utopia" } }
                has_future_dlc = { host_has_dlc = "Future Frontiers" uses_var = @undefined_here }
                loop_a = { has_loop_b = yes }
                has_loop_a = { has_loop_b = yes }
                has_loop_b = { has_loop_a = yes }
                has_unrelated = { has_global_flag = foo }
                """);
    }

    @Test
    void readsDlcsAndCategoriesFromGameFiles() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var names = catalog.settingsList().stream().map(DlcRegistry.DlcInfo::name).toList();
        assertTrue(names.containsAll(Set.of("Utopia", "Willpower", "Future Frontiers")));
        assertEquals("Expansion", catalog.settingsList().stream().filter(d -> d.name().equals("Willpower")).findFirst().orElseThrow().category());
        // unknown category does not break, lands in Other
        assertEquals("Other", catalog.settingsList().stream().filter(d -> d.name().equals("Future Frontiers")).findFirst().orElseThrow().category());
        // content packs only appear when something is gated on them
        assertFalse(names.contains("Unused Portrait Pack"));
        assertFalse(names.contains("Vipra the Vapor Species Portrait"));
    }

    @Test
    void contentPackAppearsOnceSomethingIsGatedOnIt() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        new SpeciesClassExtractor().extract(parse("NECROID = { archetype = BIOLOGICAL playable = { has_vipra_dlc = yes } }"), catalog);
        assertTrue(catalog.settingsList().stream().anyMatch(d -> d.name().equals("Vipra the Vapor Species Portrait")));
    }

    @Test
    void resolvesTriggersNestedOrAndNot() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        assertEquals(new DlcExpr.Has("Willpower"), catalog.trigger("has_force_of_will_dlc"));
        var either = catalog.trigger("has_either");
        assertEquals(Set.of("Utopia", "Willpower"), either.names());
        assertTrue(either.isAvailable(Set.of("Utopia")));
        assertTrue(either.isAvailable(Set.of("Willpower")));
        assertFalse(either.isAvailable(Set.of("Utopia", "Willpower")));
        assertTrue(catalog.trigger("has_not_utopia").isPureNegation());
    }

    @Test
    void cycleAndNonDlcTriggersAreNotGates() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        assertNull(catalog.trigger("has_loop_a"));
        assertNull(catalog.trigger("has_unrelated"));
        assertNull(catalog.trigger("has_never_heard_of_it"));
    }

    @Test
    void undefinedVariableInTriggerFileDoesNotLoseTheTriggers() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        assertEquals(new DlcExpr.Has("Future Frontiers"), catalog.trigger("has_future_dlc"));
    }

    @Test
    void futureDlcGatesCivicsOriginsClassesTraitsAndShipsets() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var disabled = Set.of("Future Frontiers");

        var civics = new CivicExtractor().extract(parse("""
                civic_new = { playable = { has_future_dlc = yes } }
                civic_old = { cost = 1 }
                civic_unknown_trigger = { playable = { has_totally_new_dlc = yes } }
                """), catalog);
        assertEquals(3, civics.size());
        assertFalse(civics.get(0).dlcRequirement().isAvailable(disabled));
        assertTrue(civics.get(0).dlcRequirement().isAvailable(Set.of()));
        assertNull(civics.get(1).dlcRequirement());
        // trigger nobody defined: not a DLC gate, app keeps working
        assertNull(civics.get(2).dlcRequirement());

        var origins = new OriginExtractor().extract(parse(
                "origin_new = { is_origin = yes playable = { host_has_dlc = \"Future Frontiers\" } }"), catalog);
        assertFalse(origins.getFirst().dlcRequirement().isAvailable(disabled));

        var classes = new SpeciesClassExtractor().extract(parse(
                "NEW = { archetype = BIOLOGICAL playable = { has_future_dlc = yes } randomized = { has_future_dlc = yes } }"), catalog);
        assertFalse(classes.getFirst().dlcRequirement().isAvailable(disabled));

        var traits = new SpeciesTraitExtractor().extract(parse("""
                trait_new = { allowed_archetypes = { BIOLOGICAL } cost = 1 initial = yes host_has_dlc = "Future Frontiers" }
                """), catalog);
        assertFalse(traits.getFirst().dlcRequirement().isAvailable(disabled));

        var shipsets = new GraphicalCultureExtractor().extract(parse(
                "new_01 = { randomized = { has_future_dlc = yes } selectable = { has_future_dlc = yes } }"), catalog);
        assertFalse(shipsets.getFirst().dlcRequirement().isAvailable(disabled));
        assertTrue(shipsets.getFirst().dlcRequirement().isAvailable(Set.of()));
    }

    @Test
    void unknownDlcNameInAGateAppearsInSettingsAndIsHonoured() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var origins = new OriginExtractor().extract(parse(
                "origin_x = { is_origin = yes playable = { host_has_dlc = \"Pack Nobody Documented\" } }"), catalog);
        assertFalse(origins.getFirst().dlcRequirement().isAvailable(Set.of("Pack Nobody Documented")));
        var info = catalog.settingsList().stream().filter(d -> d.name().equals("Pack Nobody Documented")).findFirst().orElseThrow();
        assertEquals("Other", info.category());
    }

    @Test
    void orGateAvailableWhenAnyDlcIsEnabled() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var civics = new CivicExtractor().extract(parse("""
                civic_shared = { playable = { OR = { has_utopia_dlc = yes has_force_of_will_dlc = yes } } }
                """), catalog);
        var gate = civics.getFirst().dlcRequirement();
        assertTrue(gate.isAvailable(Set.of("Utopia")));
        assertFalse(gate.isAvailable(Set.of("Utopia", "Willpower")));
        assertEquals("Utopia or Willpower", gate.display());
    }

    @Test
    void orWithNonDlcMemberIsNotTreatedAsAGate() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var civics = new CivicExtractor().extract(parse(
                "civic_x = { playable = { OR = { has_utopia_dlc = yes has_global_flag = something } } }"), catalog);
        assertNull(civics.getFirst().dlcRequirement());
    }

    @Test
    void civicRequiringAbsenceOfADlcIsStillExcluded() throws IOException {
        fakeInstall();
        var catalog = DlcCatalog.load(game);
        var civics = new CivicExtractor().extract(parse("""
                civic_replacement = { playable = { NOT = { has_utopia_dlc = yes } } }
                civic_replacement_old_form = { playable = { NOT = { host_has_dlc = "Utopia" } } }
                civic_fine = { cost = 1 }
                """), catalog);
        assertEquals(1, civics.size());
        assertEquals("civic_fine", civics.getFirst().id());
    }

    @Test
    void missingOrBrokenGameFolderFallsBackInsteadOfThrowing() {
        var catalog = DlcCatalog.load(game.resolve("does-not-exist"));
        assertFalse(catalog.settingsList().isEmpty());
        assertEquals(new DlcExpr.Has("Willpower"), catalog.trigger("has_force_of_will_dlc"));
    }

    @Test
    void legacySettingNamesMapToGameNames() {
        assertEquals("The Machine Age", DlcRegistry.canonicalName("Machine Age"));
        assertEquals("Shadows of the Shroud", DlcRegistry.canonicalName("The Shroud"));
        assertEquals("First Contact Story Pack", DlcRegistry.canonicalName("First Contact"));
        assertEquals("Megacorp", DlcRegistry.canonicalName("Megacorp"));
    }
}
