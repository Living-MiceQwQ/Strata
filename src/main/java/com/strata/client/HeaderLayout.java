package com.strata.client;

import com.strata.tactics.PlayerCombat.Tier;

/** The Numen chat band spans y+3..y+28. Leave room for both lines of agent identity. */
record HeaderLayout(int left, int sliderX, int sliderY, int adminX, int adminY) {
    static final int WIDTH = 20, TRACK = 32, HEIGHT = 10, GAP = 4, LABEL_GAP = 6;

    static HeaderLayout place(int start, int top, int menu, int tierLabel, int adminLabel) {
        int right = menu - 8;
        int admin = right - WIDTH;
        int slider = admin - GAP - adminLabel - 14 - TRACK;
        int left = slider - LABEL_GAP - tierLabel;
        if (left - start >= 72)
            return new HeaderLayout(left, slider, top + 10, admin, top + 10);
        slider = right - TRACK;
        left = Math.min(slider - LABEL_GAP - tierLabel, admin - GAP - adminLabel);
        if (left - start < 32) return null;
        return new HeaderLayout(left, slider, top + 4, admin, top + 16);
    }

    boolean overSlider(double x, double y) {
        return x >= sliderX - 3 && x <= sliderX + TRACK + 3 && y >= sliderY && y < sliderY + HEIGHT;
    }

    Tier tierAt(double x, Tier limit) {
        int index = (int) Math.round((x - sliderX) * 2 / TRACK);
        return Tier.values()[Math.clamp(index, 0, limit.ordinal())];
    }
}
