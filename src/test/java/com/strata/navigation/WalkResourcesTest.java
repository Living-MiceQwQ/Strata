package com.strata.navigation;

import com.dwinovo.numen.pathing.search.SearchResult;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class WalkResourcesTest {
    @Test
    void useSlowerAffordablePlanInsteadOfAskingForMaterials() {
        var quick = new WalkResources.Option<>(230, new WalkResources(3, true), "shaft");
        var far = new WalkResources.Option<>(460, new WalkResources(0, false), "shore");
        var choices = List.of(quick, far);
        assertEquals("shore", new WalkResources(2, true).select(choices).plan());
        assertEquals("shaft", new WalkResources(3, true).select(choices).plan());
    }

    @Test
    void missingSuppliesAreTheDeficitForTheFastestValidatedPath() {
        var pack = new WalkResources(2, false);
        var fastest = new WalkResources.Option<>(200, new WalkResources(5, true), "shaft");
        var slow = new WalkResources.Option<>(600, new WalkResources(3, false), "shore");
        var choice = pack.select(List.of(slow, fastest));
        assertEquals("shaft", choice.plan());
        assertEquals("3 building blocks, 1 door", choice.need().missingFrom(pack));
        assertEquals("", pack.missingFrom(pack));
        assertTrue(WalkResources.incomplete(SearchResult.Stop.UNLOADED));
        assertTrue(WalkResources.incomplete(SearchResult.Stop.BUDGET));
        assertTrue(WalkResources.incomplete(SearchResult.Stop.TIME));
        assertFalse(WalkResources.incomplete(SearchResult.Stop.EXHAUSTED));
    }
}
