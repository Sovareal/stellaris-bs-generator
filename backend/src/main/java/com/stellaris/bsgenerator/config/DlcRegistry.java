package com.stellaris.bsgenerator.config;

import java.util.List;
import java.util.Map;

/**
 * Last-resort DLC knowledge, used only when the game's own DLC data cannot be read
 * (see {@link com.stellaris.bsgenerator.dlc.DlcCatalog}, which derives everything from
 * {@code dlc/*}{@code /*.dlc} and {@code common/scripted_triggers} and is the normal source).
 * <p>
 * DLC names are exactly the strings the game uses in {@code host_has_dlc = "..."}, which are the
 * {@code name} fields of the {@code .dlc} files.
 */
public final class DlcRegistry {

    public record DlcInfo(String name, String category) {}

    public static final String EXPANSION = "Expansion";
    public static final String STORY_PACK = "Story Pack";
    public static final String SPECIES_PACK = "Species Pack";
    public static final String CONTENT_PACK = "Content Pack";
    public static final String OTHER = "Other";

    /** Category order in the settings UI. */
    public static final List<String> CATEGORY_ORDER = List.of(EXPANSION, STORY_PACK, SPECIES_PACK, CONTENT_PACK, OTHER);

    /** Maps the {@code category} of a {@code .dlc} file to the label shown in settings. */
    public static String categoryLabel(String dlcCategory) {
        if (dlcCategory == null) return OTHER;
        return switch (dlcCategory.trim().toLowerCase()) {
            case "expansion" -> EXPANSION;
            case "story_pack" -> STORY_PACK;
            case "species_pack" -> SPECIES_PACK;
            case "content_pack" -> CONTENT_PACK;
            default -> OTHER;
        };
    }

    /** Known DLCs as of Stellaris 4.6 (fallback only). */
    public static final List<DlcInfo> FALLBACK_DLCS = List.of(
            new DlcInfo("Utopia", EXPANSION),
            new DlcInfo("Apocalypse", EXPANSION),
            new DlcInfo("Megacorp", EXPANSION),
            new DlcInfo("Federations", EXPANSION),
            new DlcInfo("Nemesis", EXPANSION),
            new DlcInfo("Overlord", EXPANSION),
            new DlcInfo("Galactic Paragons", EXPANSION),
            new DlcInfo("Astral Planes", EXPANSION),
            new DlcInfo("The Machine Age", EXPANSION),
            new DlcInfo("Cosmic Storms", EXPANSION),
            new DlcInfo("BioGenesis", EXPANSION),
            new DlcInfo("Shadows of the Shroud", EXPANSION),
            new DlcInfo("Nomads", EXPANSION),
            new DlcInfo("Willpower", EXPANSION),
            new DlcInfo("Leviathans Story Pack", STORY_PACK),
            new DlcInfo("Synthetic Dawn Story Pack", STORY_PACK),
            new DlcInfo("Distant Stars Story Pack", STORY_PACK),
            new DlcInfo("Ancient Relics Story Pack", STORY_PACK),
            new DlcInfo("First Contact Story Pack", STORY_PACK),
            new DlcInfo("Grand Archive", STORY_PACK),
            new DlcInfo("Plantoids Species Pack", SPECIES_PACK),
            new DlcInfo("Humanoids Species Pack", SPECIES_PACK),
            new DlcInfo("Lithoids Species Pack", SPECIES_PACK),
            new DlcInfo("Necroids Species Pack", SPECIES_PACK),
            new DlcInfo("Aquatics Species Pack", SPECIES_PACK),
            new DlcInfo("Toxoids Species Pack", SPECIES_PACK),
            new DlcInfo("Infernals Species Pack", SPECIES_PACK)
    );

    /** DLC trigger name to the DLC it checks (fallback only). */
    public static final Map<String, String> FALLBACK_TRIGGERS = Map.ofEntries(
            Map.entry("has_apocalypse_dlc", "Apocalypse"),
            Map.entry("has_federations_dlc", "Federations"),
            Map.entry("has_megacorp_dlc", "Megacorp"),
            Map.entry("has_nemesis", "Nemesis"),
            Map.entry("has_overlord_dlc", "Overlord"),
            Map.entry("has_paragon_dlc", "Galactic Paragons"),
            Map.entry("has_astral_planes_dlc", "Astral Planes"),
            Map.entry("has_machine_age_dlc", "The Machine Age"),
            Map.entry("has_cosmic_storms_dlc", "Cosmic Storms"),
            Map.entry("has_biogenesis_dlc", "BioGenesis"),
            Map.entry("has_shroud_dlc", "Shadows of the Shroud"),
            Map.entry("has_nomads_dlc", "Nomads"),
            Map.entry("has_force_of_will_dlc", "Willpower"),
            Map.entry("has_leviathans", "Leviathans Story Pack"),
            Map.entry("has_synthetic_dawn", "Synthetic Dawn Story Pack"),
            Map.entry("has_distar", "Distant Stars Story Pack"),
            Map.entry("has_ancrel", "Ancient Relics Story Pack"),
            Map.entry("has_first_contact_dlc", "First Contact Story Pack"),
            Map.entry("has_grand_archive_dlc", "Grand Archive"),
            Map.entry("has_plantoids", "Plantoids Species Pack"),
            Map.entry("has_lithoids", "Lithoids Species Pack"),
            Map.entry("has_necroids", "Necroids Species Pack"),
            Map.entry("has_aquatics", "Aquatics Species Pack"),
            Map.entry("has_toxoids", "Toxoids Species Pack"),
            Map.entry("has_infernals", "Infernals Species Pack")
    );

    /**
     * Names used by earlier versions of this app in saved settings, mapped to the names the game
     * uses. Applied when settings are loaded so a user's choices survive the rename.
     */
    private static final Map<String, String> LEGACY_NAMES = Map.of(
            "Machine Age", "The Machine Age",
            "The Shroud", "Shadows of the Shroud",
            "First Contact", "First Contact Story Pack"
    );

    public static String canonicalName(String storedName) {
        return LEGACY_NAMES.getOrDefault(storedName, storedName);
    }

    private DlcRegistry() {}
}
