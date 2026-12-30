package com.strata.client;

import org.junit.jupiter.api.Test;
import com.strata.tactics.PlayerCombat.Tier;
import static org.junit.jupiter.api.Assertions.*;

class HeaderLayoutTest {
    @Test void sixTimesGuiScaleKeepsSliderAndAdminInsideUserHeader() {
        var layout = HeaderLayout.place(60, 8, 398, 54, 45);
        assertTrue(layout.left() >= 170);
        assertEquals(layout.sliderY(), layout.adminY());
        assertTrue(layout.sliderX() + HeaderLayout.TRACK < layout.adminX() - 45);
        assertTrue(layout.adminX() + HeaderLayout.WIDTH <= 391);
    }

    @Test void narrowChatStacksThenHidesWithoutCoveringNameOrMenu() {
        var layout = HeaderLayout.place(20, 0, 160, 60, 50);
        assertEquals(layout.sliderX() + HeaderLayout.TRACK, layout.adminX() + HeaderLayout.WIDTH);
        assertTrue(layout.sliderY() + HeaderLayout.HEIGHT < layout.adminY());
        assertTrue(layout.adminY() + HeaderLayout.HEIGHT <= 28);
        assertNull(HeaderLayout.place(20, 0, 120, 60, 50));
    }

    @Test void draggingSnapsToThreeStopsAndHonorsParentLimit() {
        var layout = HeaderLayout.place(60, 8, 398, 54, 45);
        int x = layout.sliderX();
        assertEquals(Tier.NO_PLAYERS, layout.tierAt(x - 20, Tier.ANY_PLAYER));
        assertEquals(Tier.OTHER_PLAYERS, layout.tierAt(x + HeaderLayout.TRACK / 2, Tier.ANY_PLAYER));
        assertEquals(Tier.ANY_PLAYER, layout.tierAt(x + HeaderLayout.TRACK, Tier.ANY_PLAYER));
        assertEquals(Tier.OTHER_PLAYERS, layout.tierAt(x + 100, Tier.OTHER_PLAYERS));
        assertEquals(Tier.NO_PLAYERS, layout.tierAt(x + 100, Tier.NO_PLAYERS));
    }
}
