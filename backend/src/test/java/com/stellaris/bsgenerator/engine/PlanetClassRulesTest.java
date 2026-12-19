package com.stellaris.bsgenerator.engine;

import com.stellaris.bsgenerator.model.requirement.Requirement;
import com.stellaris.bsgenerator.model.requirement.RequirementBlock;
import com.stellaris.bsgenerator.model.requirement.RequirementCategory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PlanetClassRulesTest {

    private static RequirementBlock block(Requirement... reqs) {
        return new RequirementBlock(Map.of(RequirementCategory.PLANET_CLASS, List.of(reqs)));
    }

    @Test
    void notForbidsOnlyThatClass() {
        var b = block(new Requirement.Not("pc_volcanic"));
        assertFalse(PlanetClassRules.allows(b, "pc_volcanic"));
        assertTrue(PlanetClassRules.allows(b, "pc_desert"));
    }

    @Test
    void norValueAndOrBehaveAsInTheGame() {
        assertFalse(PlanetClassRules.allows(block(new Requirement.Nor(List.of("pc_a", "pc_b"))), "pc_b"));
        assertTrue(PlanetClassRules.allows(block(new Requirement.Value("pc_a")), "pc_a"));
        assertFalse(PlanetClassRules.allows(block(new Requirement.Value("pc_a")), "pc_b"));
        assertTrue(PlanetClassRules.allows(block(new Requirement.Or(List.of("pc_a", "pc_b"))), "pc_b"));
        assertFalse(PlanetClassRules.allows(block(new Requirement.Or(List.of("pc_a", "pc_b"))), "pc_c"));
    }

    @Test
    void blocksWithoutPlanetRulesAllowEverything() {
        assertTrue(PlanetClassRules.allows((RequirementBlock) null, "pc_volcanic"));
        assertTrue(PlanetClassRules.allows(new RequirementBlock(Map.of()), "pc_volcanic"));
    }

    @Test
    void stateWithHomeworldClassEvaluatesThePlanetRule() {
        var evaluator = new RequirementEvaluator();
        var b = block(new Requirement.Not("pc_volcanic"));
        assertTrue(evaluator.evaluate(b, EmpireState.empty()), "deferred while the homeworld is undecided");
        assertTrue(evaluator.evaluate(b, EmpireState.empty().withHomeworldClass("pc_desert")));
        assertFalse(evaluator.evaluate(b, EmpireState.empty().withHomeworldClass("pc_volcanic")));
    }
}
