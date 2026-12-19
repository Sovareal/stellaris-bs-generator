package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.config.SettingsService;
import com.stellaris.bsgenerator.dlc.DlcExpr;
import com.stellaris.bsgenerator.model.*;
import com.stellaris.bsgenerator.parser.cache.GameDataManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.cache.annotation.Cacheable;

/**
 * Filters game entities by compatibility with the current empire state.
 * Used during generation to progressively narrow valid choices as
 * each empire component is selected.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompatibilityFilterService {

    private final GameDataManager gameDataManager;
    private final RequirementEvaluator evaluator;
    private final SettingsService settingsService;

    /**
     * Get authorities compatible with the current empire state.
     * Evaluates both potential and possible blocks.
     */
    public List<Authority> getCompatibleAuthorities(EmpireState state) {
        return gameDataManager.getAuthorities().stream()
                .filter(a -> evaluator.evaluateBoth(a.potential(), a.possible(), state))
                .toList();
    }

    /**
     * Get civics compatible with the current empire state.
     * Filters by potential (visibility), possible (validity), pickable_at_start,
     * excludes civics already selected, and respects DLC filter settings.
     */
    public List<Civic> getCompatibleCivics(EmpireState state) {
        var disabled = disabledDlcs();
        var origin = originOf(state);
        // the civics are being decided right now: an empty set must not defer civic requirements
        var civicState = state.withCivicsDecided();
        var chosen = gameDataManager.getCivics().stream()
                .filter(c -> state.civics().contains(c.id()))
                .toList();
        return gameDataManager.getCivics().stream()
                .filter(Civic::pickableAtStart)
                .filter(c -> !state.civics().contains(c.id()))
                .filter(c -> !isDlcDisabled(c.dlcRequirement(), disabled))
                .filter(c -> evaluator.evaluateBoth(c.potential(), c.possible(), civicState))
                .filter(c -> chosen.isEmpty() || keepsChosenCivicsValid(chosen, c, civicState))
                .filter(c -> origin == null || originAllowsCivic(origin, c, state))
                .toList();
    }

    /**
     * Incompatibilities are often declared on one civic only (Megacity Architects forbids
     * Environmentalist, Environmentalist says nothing). A candidate must therefore not break the
     * potential/possible of a civic that is already chosen once the candidate is added.
     */
    private boolean keepsChosenCivicsValid(List<Civic> chosen, Civic candidate, EmpireState civicState) {
        var civics = new java.util.HashSet<>(civicState.civics());
        civics.add(candidate.id());
        var withCandidate = civicState.withCivics(civics);
        for (var existing : chosen) {
            if (!evaluator.evaluateBoth(existing.potential(), existing.possible(), withCandidate)) return false;
        }
        return true;
    }

    /** Changes whenever the origin pool changes (game data reload, DLC settings); keys cached origin balancing. */
    public String originPoolKey() {
        return System.identityHashCode(gameDataManager.getOrigins()) + ":" + disabledDlcs().hashCode();
    }

    /** True if the id is a civic definition of the loaded game data (used to pick a swapped civic's icon). */
    public boolean isCivicId(String id) {
        return gameDataManager.getCivics().stream().anyMatch(c -> c.id().equals(id));
    }

    /** The origin already chosen in the state, or null while it is still undecided. */
    private Origin originOf(EmpireState state) {
        if (state.origin() == null) return null;
        return gameDataManager.getOrigins().stream()
                .filter(o -> o.id().equals(state.origin()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Restrictions are often declared on the origin side only (Lost Makers forbids three machine
     * civics, the civics themselves say nothing). Once the origin is known, a candidate civic must
     * also satisfy the origin's own potential/possible with the civic added.
     */
    private boolean originAllowsCivic(Origin origin, Civic candidate, EmpireState state) {
        var civics = new java.util.HashSet<>(state.civics());
        civics.add(candidate.id());
        return evaluator.evaluateBoth(origin.potential(), origin.possible(), state.withCivics(civics));
    }

    /**
     * Get origins compatible with the current empire state.
     * Evaluates both potential and possible blocks, and respects DLC filter settings.
     */
    public List<Origin> getCompatibleOrigins(EmpireState state) {
        var disabled = disabledDlcs();
        return gameDataManager.getOrigins().stream()
                .filter(o -> !isDlcDisabled(o.dlcRequirement(), disabled))
                .filter(o -> evaluator.evaluateBoth(o.potential(), o.possible(), state))
                .toList();
    }

    /**
     * Get species traits compatible with the given archetype and empire state.
     * Filters by allowed_archetypes, plus origin/civic/ethic restrictions.
     */
    public List<SpeciesTrait> getCompatibleTraits(String archetypeId, EmpireState state) {
        var disabled = disabledDlcs();
        return gameDataManager.getSpeciesTraits().stream()
                .filter(t -> t.allowedArchetypes().contains(archetypeId))
                .filter(t -> !isDlcDisabled(t.dlcRequirement(), disabled))
                .filter(t -> matchesAllowList(t.allowedSpeciesClasses(), state.speciesClass()))
                .filter(t -> matchesAllowList(t.allowedOrigins(), state.origin()))
                .filter(t -> matchesForbidList(t.forbiddenOrigins(), state.origin()))
                .filter(t -> matchesAllowSet(t.allowedCivics(), state.civics()))
                .filter(t -> matchesForbidSet(t.forbiddenCivics(), state.civics()))
                .filter(t -> matchesAllowSet(t.allowedEthics(), state.ethics()))
                .filter(t -> matchesForbidSet(t.forbiddenEthics(), state.ethics()))
                .toList();
    }

    /** If allowList is empty, trait is unrestricted. Otherwise, value must be in list. */
    private boolean matchesAllowList(List<String> allowList, String value) {
        return allowList.isEmpty() || (value != null && allowList.contains(value));
    }

    /** If forbidList is empty, trait is unrestricted. Otherwise, value must NOT be in list. */
    private boolean matchesForbidList(List<String> forbidList, String value) {
        return forbidList.isEmpty() || value == null || !forbidList.contains(value);
    }

    /** If allowList is empty, unrestricted. Otherwise, at least one value must be in the set. */
    private boolean matchesAllowSet(List<String> allowList, java.util.Set<String> values) {
        if (allowList.isEmpty()) return true;
        for (var allowed : allowList) {
            if (values.contains(allowed)) return true;
        }
        return false;
    }

    /** If forbidList is empty, unrestricted. Otherwise, none of the values must be in the set. */
    private boolean matchesForbidSet(List<String> forbidList, java.util.Set<String> values) {
        if (forbidList.isEmpty()) return true;
        for (var forbidden : forbidList) {
            if (values.contains(forbidden)) return false;
        }
        return true;
    }

    /**
     * Get non-gestalt ethics (for regular empire generation).
     */
    public List<Ethic> getRegularEthics() {
        // Absolute ethics cannot be chosen at empire creation (reached in play via a fanatic ethic and an ideology)
        return gameDataManager.getEthics().stream()
                .filter(e -> !e.isGestalt() && !e.absolute())
                .toList();
    }

    /**
     * Get the gestalt ethic.
     */
    public Ethic getGestaltEthic() {
        return gameDataManager.getEthics().stream()
                .filter(Ethic::isGestalt)
                .findFirst()
                .orElse(null);
    }

    /**
     * Get non-gestalt authorities.
     */
    public List<Authority> getRegularAuthorities() {
        return gameDataManager.getAuthorities().stream()
                .filter(a -> !a.isGestalt())
                .toList();
    }

    /**
     * Get gestalt authorities (hive mind, machine intelligence).
     */
    public List<Authority> getGestaltAuthorities() {
        return gameDataManager.getAuthorities().stream()
                .filter(Authority::isGestalt)
                .toList();
    }

    /**
     * Get player-selectable species archetypes (excludes PRESAPIENT, OTHER).
     */
    /** The archetype as the game defines it (no origin or civic bonuses), or null if unknown. */
    public SpeciesArchetype findArchetype(String id) {
        return gameDataManager.getSpeciesArchetypes().stream()
                .filter(a -> a.id().equals(id))
                .findFirst()
                .orElse(null);
    }

    public List<SpeciesArchetype> getSelectableArchetypes() {
        return gameDataManager.getSpeciesArchetypes().stream()
                .filter(a -> !a.id().equals("PRESAPIENT") && !a.id().equals("OTHER") && !a.id().equals("ROBOT"))
                .toList();
    }

    /**
     * Get species classes belonging to the given archetype, filtered by DLC settings.
     */
    public List<SpeciesClass> getSpeciesClassesForArchetype(String archetypeId) {
        var disabled = disabledDlcs();
        return gameDataManager.getSpeciesClasses().stream()
                .filter(sc -> sc.archetype().equals(archetypeId))
                .filter(sc -> !isDlcDisabled(sc.dlcRequirement(), disabled))
                .toList();
    }

    /** Load disabled DLC set once per filter call. */
    private java.util.Set<String> disabledDlcs() {
        var d = settingsService.load().disabledDlcs();
        return d != null ? d : Set.of();
    }

    /** True if the DLC gate cannot be satisfied with the disabled DLCs. Null gate = base game = never disabled. */
    private static boolean isDlcDisabled(DlcExpr dlcRequirement, java.util.Set<String> disabled) {
        return dlcRequirement != null && !dlcRequirement.isAvailable(disabled);
    }

    /**
     * Get all habitable planet classes (initial=yes).
     */
    public List<PlanetClass> getHabitablePlanetClasses() {
        return gameDataManager.getPlanetClasses();
    }

    /**
     * Get all player-selectable graphical cultures (shipsets).
     */
    public List<GraphicalCulture> getSelectableShipsets() {
        var disabled = disabledDlcs();
        return gameDataManager.getGraphicalCultures().stream()
                .filter(g -> !isDlcDisabled(g.dlcRequirement(), disabled))
                .toList();
    }

    /**
     * Get starting ruler traits compatible with the given leader class and empire state.
     */
    public List<StartingRulerTrait> getCompatibleRulerTraits(String leaderClass, EmpireState state) {
        return gameDataManager.getStartingRulerTraits().stream()
                .filter(t -> t.leaderClasses().contains(leaderClass))
                .filter(t -> matchesForbidList(t.forbiddenOrigins(), state.origin()))
                .filter(t -> matchesAllowSet(t.allowedEthics(), state.ethics()))
                .filter(t -> matchesAllowList(t.allowedOrigins(), state.origin()))
                .filter(t -> matchesAllowSet(t.allowedCivics(), state.civics()))
                .filter(t -> matchesForbidSet(t.forbiddenCivics(), state.civics()))
                .filter(t -> matchesForbidSet(t.forbiddenEthics(), state.ethics()))
                .toList();
    }

    /**
     * Returns the set of trait IDs whose own opposites list contains the given traitId.
     * This covers asymmetric entries in the game data where only one side declares the opposition.
     * Result is cached per traitId by Spring.
     */
    @Cacheable("inverseOpposites")
    public Set<String> getInverseOpposites(String traitId) {
        return gameDataManager.getSpeciesTraits().stream()
                .filter(t -> t.opposites().contains(traitId))
                .map(SpeciesTrait::id)
                .collect(Collectors.toSet());
    }

    /**
     * Look up a species trait by ID from the full trait list.
     */
    public SpeciesTrait findTraitById(String traitId) {
        return gameDataManager.getSpeciesTraits().stream()
                .filter(t -> t.id().equals(traitId))
                .findFirst()
                .orElse(null);
    }

    /**
     * Look up a trait's cost from the all-traits cost map (includes initial=no traits).
     * Returns 0 if the trait has no cost entry.
     */
    public int getTraitCost(String traitId) {
        return gameDataManager.getAllTraitCosts().getOrDefault(traitId, 0);
    }

    /**
     * Look up a trait's opposites from the all-traits opposites map (includes initial=no traits,
     * e.g. trait_pathogenic_genes). Used when stubbing an enforced trait whose real definition
     * isn't in the creation-eligible pool, so its conflict list isn't silently dropped.
     * Returns an empty list if the trait has no opposites entry.
     */
    public List<String> getTraitOpposites(String traitId) {
        return gameDataManager.getAllTraitOpposites().getOrDefault(traitId, List.of());
    }
}
