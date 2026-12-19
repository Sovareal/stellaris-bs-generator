package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.model.*;
import com.stellaris.bsgenerator.model.requirement.Requirement;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.model.requirement.RequirementCategory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Generates random valid Stellaris empires by progressively selecting
 * compatible components using weighted randomness.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmpireGeneratorService {

    private static final int ETHICS_BUDGET = 3;
    private static final int CIVIC_COUNT = 2;
    private static final double GESTALT_CHANCE = 0.30;
    private static final double NOMADIC_CHANCE = 0.12;
    static final List<String> ARKSHIP_TYPES = List.of(
            "civilian_arkship_tier_1", "science_arkship_tier_1", "military_arkship_tier_1"
    );
    // 3-regular path generates 3 picks/empire while fanatic path generates 1;
    // 0.65 compensates for that asymmetry and raises fanatic frequency closer to regular.
    private static final double FANATIC_ETHICS_CHANCE = 0.65;
    // ethic_fanatic_pacifist has game randomWeight=33, producing ~1%/empire vs ~6% for weight-150 fanatics.
    // Override to 150 so it matches the rest of the fanatic pool.
    private static final Map<String, Integer> FANATIC_ETHICS_WEIGHT_OVERRIDES = Map.of(
            "ethic_fanatic_pacifist", 150
    );
    private static final List<String> LEADER_CLASSES = List.of("official", "commander", "scientist");

    static final int SECONDARY_SPECIES_BUDGET = 2;
    static final int SECONDARY_SPECIES_MAX_PICKS = 5;
    private static final Map<String, Integer> ENFORCED_TRAIT_COSTS = Map.of(
            "trait_syncretic_proles", 1,
            "trait_cybernetic", 0,
            "trait_hive_mind", 0
    );

    /** Luminary leader trait budget and max picks for origin_legendary_leader. */
    static final int LUMINARY_BUDGET = 1;
    static final int LUMINARY_MAX_PICKS = 3;

    /** Origins that fix the homeworld planet type (skip random selection). */
    private static final Map<String, String> ORIGIN_FIXED_PLANETS = Map.ofEntries(
            Map.entry("origin_life_seeded", "pc_gaia"),
            Map.entry("origin_void_dwellers", "pc_habitat"),
            Map.entry("origin_post_apocalyptic", "pc_nuked"),
            Map.entry("origin_machine", "pc_machine"),
            Map.entry("origin_remnants", "pc_relic"),
            Map.entry("origin_shattered_ring", "pc_ringworld_habitable"),
            Map.entry("origin_ocean_paradise", "pc_ocean"),
            Map.entry("origin_red_giant", "pc_volcanic"),
            Map.entry("origin_cosmic_dawn", "pc_volcanic"),
            Map.entry("origin_void_machines", "pc_habitat")
    );

    private final CompatibilityFilterService filterService;
    private final RequirementEvaluator evaluator;

    private Random random = new Random();

    /** Makes generation reproducible (tests, bug reports). Production uses an unseeded random. */
    void seed(long seed) {
        this.random = new Random(seed);
    }

    /**
     * Generate a complete random empire.
     *
     * @return a valid GeneratedEmpire
     * @throws GenerationException if no valid combination can be found
     */
    /** The empire so far, up to the point where the origin is picked against it. */
    private record Draft(boolean nomadic, List<Ethic> ethics, Authority authority, SpeciesArchetype archetype,
                         String speciesClass, List<Civic> civics, EmpireState state) {}

    /** Steps 0 to 4 of generation: nomadic flag, ethics, authority, species archetype and class, first civics. */
    private Draft draft() {
        // 0. Decide nomadic before any selection — IS_NOMADIC must be evaluable from the start
        boolean nomadic = shouldGenerateNomadic();

        // 1. Pick ethics (total cost = 3)
        List<Ethic> ethics = pickEthics();
        var state = EmpireState.empty()
                .withNomadic(nomadic)
                .withEthics(toIdSet(ethics));

        // 2. Pick compatible authority
        Authority authority = pickAuthority(state);
        state = state.withAuthority(authority.id());

        // 3. Pick species archetype and species class (before origin/civics so they can validate)
        SpeciesArchetype archetype = pickArchetype(state);
        state = state.withSpeciesArchetype(archetype.id());
        String speciesClass = pickSpeciesClass(archetype);
        state = state.withSpeciesClass(speciesClass);

        // 4. Pick compatible civics (now with archetype in state)
        List<Civic> civics = pickCivics(state, CIVIC_COUNT);
        state = state.withCivics(toIdSet(civics));
        return new Draft(nomadic, ethics, authority, archetype, speciesClass, civics, state);
    }

    public GeneratedEmpire generate() {
        var draft = draft();
        boolean nomadic = draft.nomadic();
        List<Ethic> ethics = draft.ethics();
        Authority authority = draft.authority();
        SpeciesArchetype archetype = draft.archetype();
        String speciesClass = draft.speciesClass();
        List<Civic> civics = draft.civics();
        var state = draft.state();

        // 5. Pick compatible origin (now with archetype + species class in state)
        Origin origin = pickOrigin(state);
        state = state.withOrigin(origin.id());
        // Origins with a fixed homeworld (Red Giant, Cosmic Dawn: Volcanic) are checked against civic planet restrictions
        state = withFixedHomeworld(state, origin);

        // 5b. Post-validate civics against origin (some origins restrict civics)
        int civicSlots = civicSlots(origin);
        if (!civicsStillValid(civics, state)) {
            // Start over with the origin known; the rejected civics must not constrain the new picks
            civics = pickCivics(state.withCivics(Set.of()), civicSlots);
            state = state.withCivics(toIdSet(civics));
        }

        // 5c. Origins that grant civic slots (Great Mosaic: 3 instead of 2) get the extra civics now
        //     that the origin is known
        civics = fillCivicSlots(state, civics, civicSlots);
        state = state.withCivics(toIdSet(civics));

        // 5d. The origin and civics now known grant extra trait points and picks (Overtuned, Natural Design, ...)
        archetype = TraitBudget.apply(archetype, origin, civics);

        // 6. Build enforced-only trait list — random traits start empty; user rolls one by one
        var allEnforcedTraitIds = collectEnforcedTraitIds(origin, civics);
        List<SpeciesTrait> traits = prependEnforcedTraits(allEnforcedTraitIds, List.of());

        // traitPointsUsed = sum of ALL enforced trait costs (origin-enforced count toward budget)
        int pointsUsed = traits.stream().mapToInt(SpeciesTrait::cost).sum();

        // 7. Pick homeworld planet (or arkship, if nomadic)
        PlanetClass homeworld;
        PlanetClass habPref;
        String arkshipType = null;
        if (nomadic) {
            homeworld = new PlanetClass("pc_ark", "fixed");
            habPref = homeworld;
            arkshipType = pickArkshipType();
        } else {
            homeworld = pickHomeworld(origin, traits, speciesClass, civics);
            habPref = pickHabitabilityPreference(origin, homeworld);
        }

        // 8. Pick random shipset (constrained by origin/civic graphical_culture requirements)
        GraphicalCulture shipset = pickShipset(origin, civics);

        // 9. Pick leader class and starting trait(s)
        String leaderClass = pickLeaderClass();
        List<StartingRulerTrait> leaderTraits = pickLeaderTraits(leaderClass, state);

        // 10. Generate secondary species if origin/civic requires one
        SecondarySpecies secondarySpecies = generateSecondarySpecies(origin, civics, speciesClass);

        log.info("Generated empire: ethics={}, authority={}, civics={}, origin={}, archetype={}, speciesClass={}, traits={} ({}/{}pts), homeworld={}, habPref={}, shipset={}, leader={}/{}, secondarySpecies={}, nomadic={}, arkshipType={}",
                ethics.stream().map(Ethic::id).toList(),
                authority.id(),
                civics.stream().map(Civic::id).toList(),
                origin.id(),
                archetype.id(), speciesClass,
                traits.stream().map(SpeciesTrait::id).toList(),
                pointsUsed, archetype.traitPoints(),
                homeworld.id(), habPref.id(), shipset.id(),
                leaderClass, leaderTraits.stream().map(StartingRulerTrait::id).toList(),
                secondarySpecies != null ? secondarySpecies.speciesClass() : "none",
                nomadic, arkshipType);

        return new GeneratedEmpire(ethics, authority, civics, origin,
                archetype, speciesClass, traits, pointsUsed, archetype.traitPoints(),
                homeworld, habPref, shipset, leaderClass, leaderTraits, secondarySpecies,
                nomadic, arkshipType);
    }

    /**
     * 12% chance of a nomadic empire when Nomads DLC content is in the compatible pool;
     * falls back to non-nomadic silently if no nomadic origin is available (DLC disabled).
     */
    private boolean shouldGenerateNomadic() {
        if (random.nextDouble() >= NOMADIC_CHANCE) return false;
        var testState = EmpireState.empty().withNomadic(true);
        return !filterService.getCompatibleOrigins(testState).isEmpty();
    }

    String pickArkshipType() {
        return ARKSHIP_TYPES.get(random.nextInt(ARKSHIP_TYPES.size()));
    }

    /**
     * Generate a secondary species if the origin or any civic requires one.
     * Origin is checked first, then civics (first match wins).
     */
    SecondarySpecies generateSecondarySpecies(Origin origin, List<Civic> civics, String primarySpeciesClass) {
        // Find the first secondary species config: origin first, then civics
        SecondarySpeciesConfig config = origin.secondarySpecies();
        if (config == null) {
            config = civics.stream()
                    .map(Civic::secondarySpecies)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
        if (config == null) return null;

        // Pick a biological species class different from primary
        var bioClasses = filterService.getSpeciesClassesForArchetype("BIOLOGICAL");
        var candidates = bioClasses.stream()
                .filter(sc -> !sc.id().equals(primarySpeciesClass))
                .toList();
        if (candidates.isEmpty()) candidates = bioClasses;
        String secondaryClass = candidates.get(random.nextInt(candidates.size())).id();

        // Resolve enforced traits — use real trait data when available to get correct opposites and iconPath
        List<SpeciesTrait> enforcedTraits = config.enforcedTraitIds().stream()
                .map(traitId -> {
                    int costOverride = ENFORCED_TRAIT_COSTS.getOrDefault(traitId, 0);
                    var real = filterService.findTraitById(traitId);
                    if (real != null) {
                        return new SpeciesTrait(
                                real.id(), costOverride,
                                real.allowedArchetypes(), real.allowedSpeciesClasses(),
                                real.allowedPlanetClasses(), real.opposites(),
                                true, false, real.dlcRequirement(), real.tags(),
                                real.allowedOrigins(), real.forbiddenOrigins(),
                                real.allowedCivics(), real.forbiddenCivics(),
                                real.allowedEthics(), real.forbiddenEthics(),
                                real.iconPath());
                    }
                    // Fallback stub (trait not in creation pool) -- still pull its opposites from
                    // the all-traits map so conflict exclusion works for initial=no traits
                    return new SpeciesTrait(
                            traitId, costOverride,
                            List.of("BIOLOGICAL"), List.of(), List.of(), filterService.getTraitOpposites(traitId),
                            true, false, null, List.of(),
                            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);
                })
                .toList();

        int enforcedCost = enforcedTraits.stream().mapToInt(SpeciesTrait::cost).sum();

        // Return enforced-only — additional traits are rolled interactively by the user
        return new SecondarySpecies(
                config.title(),
                secondaryClass,
                enforcedTraits,
                List.of(),
                enforcedCost,
                SECONDARY_SPECIES_BUDGET,
                SECONDARY_SPECIES_MAX_PICKS
        );
    }

    private List<Ethic> pickEthics() {
        // ~15% chance to generate a gestalt consciousness empire
        if (random.nextDouble() < GESTALT_CHANCE) {
            var gestalt = filterService.getGestaltEthic();
            if (gestalt != null) {
                return List.of(gestalt);
            }
        }

        var regularEthics = filterService.getRegularEthics();

        // Split into fanatic (cost 2) and regular (cost 1)
        var fanaticEthics = regularEthics.stream().filter(Ethic::isFanatic).toList();
        var normalEthics = regularEthics.stream().filter(e -> !e.isFanatic()).toList();

        if (!fanaticEthics.isEmpty() && random.nextDouble() < FANATIC_ETHICS_CHANCE) {
            // Fanatic (cost 2) + regular (cost 1)
            var fanatic = WeightedRandom.select(fanaticEthics,
                    e -> FANATIC_ETHICS_WEIGHT_OVERRIDES.getOrDefault(e.id(), e.randomWeight()),
                    random);
            // Regular must be from a different axis than the fanatic
            var compatible = normalEthics.stream()
                    .filter(e -> !isSameAxis(e, fanatic))
                    .toList();
            if (!compatible.isEmpty()) {
                var regular = WeightedRandom.select(compatible, Ethic::randomWeight, random);
                return List.of(fanatic, regular);
            }
        }

        // Three regular ethics (cost 1 each), all from different axes
        return pickThreeRegularEthics(normalEthics);
    }

    private List<Ethic> pickThreeRegularEthics(List<Ethic> normalEthics) {
        List<Ethic> picked = new ArrayList<>();
        List<Ethic> remaining = new ArrayList<>(normalEthics);

        for (int i = 0; i < 3 && !remaining.isEmpty(); i++) {
            var choice = WeightedRandom.select(remaining, Ethic::randomWeight, random);
            picked.add(choice);
            // Remove same-axis ethics (the chosen one and its fanatic variant share an axis)
            remaining.removeIf(e -> isSameAxis(e, choice));
        }

        if (picked.size() < 3) {
            throw new GenerationException("Could not pick 3 compatible ethics");
        }
        return picked;
    }

    /**
     * Check if two ethics are on the same axis (e.g., authoritarian/egalitarian).
     * Two ethics are on the same axis if:
     * - They share the same category (e.g., "col" for authoritarian/egalitarian), or
     * - One is a variant of the other (fanatic/regular link)
     */
    private boolean isSameAxis(Ethic a, Ethic b) {
        if (a.id().equals(b.id())) return true;
        // Fanatic/regular variant link
        if (a.id().equals(b.regularVariant()) || a.id().equals(b.fanaticVariant())) return true;
        if (b.id().equals(a.regularVariant()) || b.id().equals(a.fanaticVariant())) return true;
        // Same category = same axis (authoritarian/egalitarian both have category "col")
        if (a.category() != null && a.category().equals(b.category())) return true;
        return false;
    }

    private Authority pickAuthority(EmpireState state) {
        var compatible = filterService.getCompatibleAuthorities(state);
        if (compatible.isEmpty()) {
            throw new GenerationException("No compatible authorities for ethics: " + state.ethics());
        }
        return WeightedRandom.select(compatible, Authority::randomWeight, random);
    }

    /** Civic slots an empire with this origin starts with: 2, plus whatever the origin grants. */
    static int civicSlots(Origin origin) {
        return CIVIC_COUNT + Math.max(0, origin.extraCivicSlots());
    }

    /**
     * Extends {@code civics} to {@code slots} entries by picking compatible civics for the given
     * state (which must already contain the origin and the current civics). Returns the list
     * unchanged when it is already full.
     */
    List<Civic> fillCivicSlots(EmpireState state, List<Civic> civics, int slots) {
        if (civics.size() >= slots) return civics;
        var filled = new ArrayList<>(civics);
        filled.addAll(pickCivics(state, slots - civics.size()));
        return List.copyOf(filled);
    }

    /** Package-private: picks CIVIC_COUNT civics for a given state. Used by RerollService. */
    List<Civic> pickCivicsForState(EmpireState state) {
        return pickCivics(state, CIVIC_COUNT);
    }

    private List<Civic> pickCivics(EmpireState state, int count) {
        List<Civic> picked = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            var compatible = filterService.getCompatibleCivics(state);
            if (compatible.isEmpty()) {
                throw new GenerationException("No compatible civics for current state (picked " + picked.size() + "/" + count + ")");
            }
            var civic = WeightedRandom.select(compatible, Civic::randomWeight, random);
            picked.add(civic);
            // Update state with newly selected civic
            var newCivics = new HashSet<>(state.civics());
            newCivics.add(civic.id());
            state = state.withCivics(newCivics);
        }

        return picked;
    }

    private static final int ORIGIN_CALIBRATION_SAMPLES = 4000;
    private static final long ORIGIN_CALIBRATION_SEED = 0x0121_0F7CL;

    /** Calibrated origin weights and the data they were fitted for (origins and DLC settings). */
    private OriginBalancer.Fit originFit;
    private String originFitKey;

    /**
     * Picks the origin among those compatible with the state. Weights are fitted so that every origin is generated at about
     * the same rate (see {@link OriginBalancer}), instead of hand tuned promotion tiers.
     */
    Origin pickOrigin(EmpireState state) {
        var compatible = filterService.getCompatibleOrigins(state);
        if (compatible.isEmpty()) {
            throw new GenerationException("No compatible origins for current state");
        }
        var weights = originFit().weights();
        return WeightedRandom.select(compatible, o -> weights.getOrDefault(o.id(), 1000), random);
    }

    /** Calibrates in the background as soon as game data is ready, so the first Generate does not wait for it. */
    @org.springframework.context.event.EventListener
    void onGameDataLoaded(com.stellaris.bsgenerator.parser.cache.GameDataLoadedEvent event) {
        var thread = new Thread(() -> {
            try {
                originFit();
            } catch (RuntimeException e) {
                log.warn("Origin calibration failed, it will run on the first generation: {}", e.getMessage());
            }
        }, "origin-calibration");
        thread.setDaemon(true);
        thread.start();
    }

    /** The fitted origin weights, recalibrated when the game data or the DLC settings change. */
    synchronized OriginBalancer.Fit originFit() {
        String key = filterService.originPoolKey();
        if (originFit == null || !key.equals(originFitKey)) {
            originFit = calibrateOrigins();
            originFitKey = key;
        }
        return originFit;
    }

    private OriginBalancer.Fit calibrateOrigins() {
        long start = System.currentTimeMillis();
        Random saved = random;
        random = new Random(ORIGIN_CALIBRATION_SEED);   // deterministic and independent of the user's random stream
        var sets = new ArrayList<List<String>>();
        try {
            for (int i = 0; i < ORIGIN_CALIBRATION_SAMPLES; i++) {
                try {
                    sets.add(filterService.getCompatibleOrigins(draft().state()).stream().map(Origin::id).toList());
                } catch (GenerationException ignored) {
                    // an unreachable configuration contributes nothing
                }
            }
        } finally {
            random = saved;
        }
        var fit = OriginBalancer.fit(sets);
        log.info("Calibrated origin weights from {} sampled empires in {} ms", sets.size(), System.currentTimeMillis() - start);
        return fit;
    }

    private SpeciesArchetype pickArchetype(EmpireState state) {
        var archetypes = filterService.getSelectableArchetypes();

        // For gestalt empires, filter by authority requirements
        if (state.ethics().contains("ethic_gestalt_consciousness")) {
            if ("auth_machine_intelligence".equals(state.authority())) {
                // Machine intelligence needs MACHINE or ROBOT archetype
                archetypes = archetypes.stream().filter(SpeciesArchetype::robotic).toList();
            } else {
                // Hive mind needs non-robotic archetype
                archetypes = archetypes.stream().filter(a -> !a.robotic()).toList();
            }
        } else {
            // Regular empires use non-robotic archetypes
            archetypes = archetypes.stream().filter(a -> !a.robotic()).toList();
        }

        if (archetypes.isEmpty()) {
            throw new GenerationException("No compatible species archetypes");
        }

        // Weight each archetype by its effective species class weight sum so that
        // P(class c) = weight(c) / total_weight across all archetypes.
        // Without this, BIOLOGICAL (13 classes) and LITHOID (1 class) each get 50%,
        // inflating LITHOID to ~42% of non-machine empires.
        return WeightedRandom.select(archetypes,
                a -> filterService.getSpeciesClassesForArchetype(a.id()).stream()
                        .mapToInt(sc -> SPECIES_CLASS_WEIGHTS.getOrDefault(sc.id(), 1))
                        .sum(),
                random);
    }

    // Per-class weights for species classes that gate exclusively restricted origins.
    // Classes not listed default to 1x weight.
    // DLC-locked classes (INF, MINDWARDEN, BIOGENESIS_01) are excluded by the extractor
    // and do not appear in the pool, so their weights here have no effect.
    private static final Map<String, Integer> SPECIES_CLASS_WEIGHTS = Map.of(
            "FUN",   7,  // Fungoid   — gates origin_fruitful
            "PLANT", 7   // Plantoid  — gates origin_fruitful, origin_tree_of_life
    );

    private String pickSpeciesClass(SpeciesArchetype archetype) {
        var classes = filterService.getSpeciesClassesForArchetype(archetype.id());
        if (classes.isEmpty()) {
            // Fallback: use archetype id as species class (e.g., MACHINE archetype → MACHINE class)
            return archetype.id();
        }
        return WeightedRandom.select(classes,
                sc -> SPECIES_CLASS_WEIGHTS.getOrDefault(sc.id(), 1),
                random).id();
    }

    private List<SpeciesTrait> prependEnforcedTraits(List<String> enforcedTraitIds, List<SpeciesTrait> pickedTraits) {
        if (enforcedTraitIds.isEmpty()) return pickedTraits;

        List<SpeciesTrait> result = new ArrayList<>();
        for (var traitId : enforcedTraitIds) {
            var realTrait = filterService.findTraitById(traitId);
            if (realTrait != null) {
                // Use real trait data including real cost (for display) — budget calc excludes enforced traits separately
                result.add(new SpeciesTrait(
                        realTrait.id(), realTrait.cost(),
                        realTrait.allowedArchetypes(), realTrait.allowedSpeciesClasses(),
                        realTrait.allowedPlanetClasses(), realTrait.opposites(),
                        true, false, realTrait.dlcRequirement(), realTrait.tags(),
                        realTrait.allowedOrigins(), realTrait.forbiddenOrigins(),
                        realTrait.allowedCivics(), realTrait.forbiddenCivics(),
                        realTrait.allowedEthics(), realTrait.forbiddenEthics(),
                        realTrait.iconPath()));
            } else {
                // Stub for initial=no traits (malleable_genes, necrophage, etc.)
                // Look up the real cost and opposites from the all-traits maps so both display
                // correctly and conflicting traits still get excluded from later random picks
                int traitCost = filterService.getTraitCost(traitId);
                List<String> traitOpposites = filterService.getTraitOpposites(traitId);
                result.add(new SpeciesTrait(
                        traitId, traitCost,
                        List.of(), List.of(), List.of(), traitOpposites,
                        true, false, null, List.of(),
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null));
            }
        }
        result.addAll(pickedTraits);
        return result;
    }

    /** Cold planet types that Infernal species cannot inhabit. */
    private static final Set<String> INF_REMOVED_PLANETS = Set.of("pc_arctic", "pc_alpine", "pc_tundra");

    /** The planet class an origin fixes for the homeworld, or null if the homeworld is picked. */
    static String fixedHomeworldOf(Origin origin) {
        return ORIGIN_FIXED_PLANETS.get(origin.id());
    }

    /** The state with the origin's fixed homeworld class, if it has one. */
    static EmpireState withFixedHomeworld(EmpireState state, Origin origin) {
        String fixed = fixedHomeworldOf(origin);
        return fixed != null ? state.withHomeworldClass(fixed) : state.withHomeworldClass(null);
    }

    PlanetClass pickHomeworld(Origin origin, List<SpeciesTrait> traits, String speciesClass, List<Civic> civics) {
        String fixedPlanet = ORIGIN_FIXED_PLANETS.get(origin.id());
        if (fixedPlanet != null) {
            return new PlanetClass(fixedPlanet, "fixed");
        }

        // Constrain by trait allowed_planet_classes (e.g., Aquatic → pc_ocean only)
        Set<String> traitPlanetRestriction = collectTraitPlanetClasses(traits);
        var planets = pickableHomeworlds(origin, speciesClass, civics);
        if (!traitPlanetRestriction.isEmpty()) {
            planets = new ArrayList<>(planets.stream()
                    .filter(p -> traitPlanetRestriction.contains(p.id()))
                    .toList());
        }

        if (planets.isEmpty()) {
            throw new GenerationException("No habitable planet classes available (origin " + origin.id() + ", species class " + speciesClass
                    + ", trait planet classes " + traitPlanetRestriction + ", civics " + civics.stream().map(Civic::id).toList() + ")");
        }
        return planets.get(random.nextInt(planets.size()));
    }

    /**
     * Planet classes a homeworld can be picked from before trait restrictions: the habitable classes (Infernal
     * species trade cold worlds for Volcanic) that origin and civics allow.
     */
    List<PlanetClass> pickableHomeworlds(Origin origin, String speciesClass, List<Civic> civics) {
        var planets = new ArrayList<>(filterService.getHabitablePlanetClasses());
        if ("INF".equals(speciesClass)) {
            if (planets.stream().noneMatch(p -> "pc_volcanic".equals(p.id()))) {
                planets.add(new PlanetClass("pc_volcanic", "volcanic"));
            }
            planets.removeIf(p -> INF_REMOVED_PLANETS.contains(p.id()));
        }
        // Civics and origin may forbid classes (Agrarian Idyll, Catalytic Processing, Tree of Life: no Volcanic homeworld)
        planets.removeIf(p -> !PlanetClassRules.allows(origin, civics, p.id()));
        return planets;
    }

    /** Planet classes only arks and habitats offer. */
    private static final Set<String> SPACE_BORNE_CLASSES = Set.of("pc_ark", "pc_habitat");

    /**
     * Whether a trait can be added without leaving the empire without a possible homeworld. A trait with
     * allowed_planet_classes (Aquatic: Ocean; Terraphobic: Ark and Habitat) needs a homeworld in its classes
     * that every other trait, the origin and the civics also accept.
     *
     * Origins with a fixed homeworld and nomadic empires override the classes of ordinary traits (Anglers
     * enforce Aquatic on a Gaia start in the game), so there only traits bound to arks and habitats are
     * checked: Terraphobic needs the Ark or Habitat start the game demands.
     */
    boolean traitFitsHomeworld(SpeciesTrait candidate, List<SpeciesTrait> current, Origin origin,
                               String speciesClass, List<Civic> civics, boolean nomadic) {
        if (candidate.allowedPlanetClasses().isEmpty()) return true;
        String fixed = nomadic ? "pc_ark" : fixedHomeworldOf(origin);
        if (fixed != null) {
            return !SPACE_BORNE_CLASSES.containsAll(candidate.allowedPlanetClasses())
                    || candidate.allowedPlanetClasses().contains(fixed);
        }
        var combined = new ArrayList<>(current);
        combined.add(candidate);
        Set<String> restriction = restrictionOf(combined);
        return pickableHomeworlds(origin, speciesClass, civics).stream().anyMatch(p -> restriction.contains(p.id()));
    }

    /**
     * Determine habitability preference for the species.
     * - If origin explicitly sets habitability_preference → fixed to that
     * - If origin has a fixed homeworld but no hab pref (Remnants, Post-Apocalyptic) → random standard type
     * - Otherwise → same as homeworld
     */
    PlanetClass pickHabitabilityPreference(Origin origin, PlanetClass homeworld) {
        // Origin explicitly defines habitability preference
        if (origin.habitabilityPreference() != null) {
            String habPrefId = origin.habitabilityPreference();
            return filterService.getHabitablePlanetClasses().stream()
                    .filter(p -> p.id().equals(habPrefId))
                    .findFirst()
                    .orElse(new PlanetClass(habPrefId, "fixed"));
        }

        // Origin has fixed homeworld but no hab pref → random from standard types
        if (ORIGIN_FIXED_PLANETS.containsKey(origin.id())) {
            var standard = filterService.getHabitablePlanetClasses();
            if (!standard.isEmpty()) {
                return standard.get(random.nextInt(standard.size()));
            }
        }

        // Default: same as homeworld
        return homeworld;
    }

    /**
     * Collect the intersection of allowed_planet_classes from all traits that have restrictions.
     * If multiple traits restrict planet classes, the homeworld must satisfy ALL of them.
     */
    Set<String> collectTraitPlanetClasses(List<SpeciesTrait> traits) {
        return traits.stream().anyMatch(t -> !t.allowedPlanetClasses().isEmpty()) ? restrictionOf(traits) : Set.of();
    }

    /**
     * The classes every restricting trait accepts. Unlike {@link #collectTraitPlanetClasses} an empty result means
     * the traits contradict each other (no class left), and a list without restricting traits returns an empty set
     * too, so callers must check for restricting traits first.
     */
    private static Set<String> restrictionOf(List<SpeciesTrait> traits) {
        Set<String> result = null;
        for (var trait : traits) {
            if (!trait.allowedPlanetClasses().isEmpty()) {
                if (result == null) {
                    result = new HashSet<>(trait.allowedPlanetClasses());
                } else {
                    result.retainAll(trait.allowedPlanetClasses());
                }
            }
        }
        return result != null ? result : Set.of();
    }

    /**
     * Build the full species trait list (enforced + random) for the given state.
     * Package-private so RerollService can call it when regenerating traits after an origin reroll.
     */
    /**
     * Build the enforced-only species trait list for the given origin + civics.
     * Random traits are not included — the user rolls them one by one after generation.
     * Package-private so RerollService can call it when regenerating traits after an origin/civic reroll.
     */
    List<SpeciesTrait> buildSpeciesTraits(SpeciesArchetype archetype, EmpireState state, Origin origin, List<Civic> civics) {
        var allEnforcedTraitIds = collectEnforcedTraitIds(origin, civics);
        return prependEnforcedTraits(allEnforcedTraitIds, List.of());
    }

    List<String> collectEnforcedTraitIds(Origin origin, List<Civic> civics) {
        var result = new ArrayList<>(origin.enforcedTraitIds());
        for (var civic : civics) {
            for (var traitId : civic.enforcedTraitIds()) {
                if (!result.contains(traitId)) result.add(traitId);
            }
        }
        return result;
    }

    /** Collect only civic-enforced trait IDs (count against picks and budget). */
    List<String> collectCivicEnforcedTraitIds(List<Civic> civics) {
        var result = new ArrayList<String>();
        for (var civic : civics) {
            for (var traitId : civic.enforcedTraitIds()) {
                if (!result.contains(traitId)) result.add(traitId);
            }
        }
        return result;
    }

    private GraphicalCulture pickShipset(Origin origin, List<Civic> civics) {
        var shipsets = filterService.getSelectableShipsets();

        var requiredIds = new HashSet<String>();
        requiredIds.addAll(origin.requiredShipsetIds());
        for (var civic : civics) requiredIds.addAll(civic.requiredShipsetIds());

        var excludedIds = new HashSet<String>();
        excludedIds.addAll(origin.excludedShipsetIds());
        for (var civic : civics) excludedIds.addAll(civic.excludedShipsetIds());

        var candidates = shipsets.stream()
                .filter(s -> requiredIds.isEmpty() || requiredIds.contains(s.id()))
                .filter(s -> !excludedIds.contains(s.id()))
                .toList();

        // Required IDs may reference non-player-selectable cultures (e.g. wilderness_01).
        // Fall back to exclusion-only filter, then to the full list.
        if (candidates.isEmpty()) {
            candidates = shipsets.stream()
                    .filter(s -> !excludedIds.contains(s.id()))
                    .toList();
        }
        if (candidates.isEmpty()) {
            candidates = shipsets;
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    private String pickLeaderClass() {
        return LEADER_CLASSES.get(random.nextInt(LEADER_CLASSES.size()));
    }

    /**
     * Pick leader traits. For origin_legendary_leader (luminary mode), picks multiple traits
     * within a point budget. For regular origins, picks 0 or 1 trait.
     */
    List<StartingRulerTrait> pickLeaderTraits(String leaderClass, EmpireState state) {
        var compatible = filterService.getCompatibleRulerTraits(leaderClass, state);
        if (compatible.isEmpty()) {
            return List.of();
        }

        boolean isLuminary = "origin_legendary_leader".equals(state.origin());
        if (isLuminary) {
            // Luminary leader traits start empty — user rolls them one by one via "Roll Leader Trait"
            return List.of();
        }

        // Regular: pick 0 or 1 trait
        var trait = compatible.get(random.nextInt(compatible.size()));
        return List.of(trait);
    }

    /**
     * Pick luminary leader traits: budget=1, max 3 picks (up to 2 positive + 1 negative).
     * Respects opposites and ethics-based filtering (already done by filterService).
     */
    private List<StartingRulerTrait> pickLuminaryTraits(List<StartingRulerTrait> compatible) {
        var positive = compatible.stream().filter(t -> t.cost() > 0).toList();
        var negative = compatible.stream().filter(t -> t.cost() < 0).toList();

        List<StartingRulerTrait> picked = new ArrayList<>();
        Set<String> pickedIds = new HashSet<>();
        Set<String> excludedByOpposites = new HashSet<>();
        int pointsSpent = 0;

        // Shuffle both pools
        var shuffledPositive = new ArrayList<>(positive);
        var shuffledNegative = new ArrayList<>(negative);
        Collections.shuffle(shuffledPositive, random);
        Collections.shuffle(shuffledNegative, random);

        // Try to pick positive traits first, then optionally a negative
        var allShuffled = new ArrayList<StartingRulerTrait>();
        allShuffled.addAll(shuffledPositive);
        allShuffled.addAll(shuffledNegative);

        for (var trait : allShuffled) {
            if (picked.size() >= LUMINARY_MAX_PICKS) break;
            if (pickedIds.contains(trait.id())) continue;
            if (excludedByOpposites.contains(trait.id())) continue;

            int newTotal = pointsSpent + trait.cost();
            if (newTotal > LUMINARY_BUDGET) continue;
            if (newTotal < 0) continue;

            picked.add(trait);
            pickedIds.add(trait.id());
            pointsSpent = newTotal;
            excludedByOpposites.addAll(trait.opposites());
        }

        return picked;
    }

    private boolean civicsStillValid(List<Civic> civics, EmpireState state) {
        for (var civic : civics) {
            if (!evaluator.evaluateBoth(civic.potential(), civic.possible(), state.withCivicsDecided())) {
                return false;
            }
        }
        return true;
    }

    private Set<String> toIdSet(List<? extends Record> entities) {
        var set = new HashSet<String>();
        for (var entity : entities) {
            if (entity instanceof Ethic e) set.add(e.id());
            else if (entity instanceof Civic c) set.add(c.id());
        }
        return set;
    }
}
