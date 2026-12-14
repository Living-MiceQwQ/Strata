package com.strata.navigation;

import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.Semantics;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalTravelTest {
    @BeforeAll
    static void bootstrap() {
        NavigationWorld.bootstrap();
    }

    @Test
    void onlyTheRequestedPortalKindIsPermittedOnThisTripAndItsReplans() {
        RouteSpec ordinary = RouteSpec.defaults();
        RouteSpec through = PortalTravel.allow(ordinary, Blocks.END_PORTAL);
        int hazard = Semantics.bit(Semantics.Kind.HAZARD);
        int lava = Semantics.bit(Semantics.Kind.LAVA);
        assertEquals(0, PortalTravel.mask(through, Blocks.END_PORTAL, hazard));
        assertEquals(lava, PortalTravel.mask(through.edit().build(), Blocks.END_PORTAL, hazard | lava));
        assertEquals(hazard, PortalTravel.mask(ordinary, Blocks.END_PORTAL, hazard));
        assertEquals(hazard, PortalTravel.mask(through, Blocks.END_GATEWAY, hazard));
        assertEquals(hazard, PortalTravel.mask(through, Blocks.FIRE, hazard));
        assertSame(ordinary, PortalTravel.allow(ordinary, Blocks.CACTUS));
    }
}
