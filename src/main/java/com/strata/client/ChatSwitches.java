package com.strata.client;

import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.widget.Toggle;
import com.strata.agent.AgentSettings.Change;
import com.strata.agent.AgentSettings.Request;
import com.strata.agent.AgentSettings.State;
import com.strata.tactics.PlayerCombat.Tier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Util;

import java.util.UUID;

/** A drag previews locally. Only release in the same conversation can send a tier change. */
public final class ChatSwitches {
    private final Toggle admin = new Toggle(false, ignored -> {});
    private UUID selected;
    private State state;
    private Tier preview;
    private boolean pending;
    private boolean writing;
    private long refreshAt;
    private HeaderLayout layout;

    public void beginFrame() {
        if (layout == null) {
            selected = null;
            preview = null;
        }
        layout = null;
    }

    public void receive(State reply) {
        if (!reply.body().equals(selected)) return;
        state = reply;
        preview = null;
        pending = false;
        writing = false;
        refreshAt = Util.getMillis() + 2000;
    }

    private void send(Change change, Tier tier) {
        pending = true;
        writing = change != Change.READ;
        refreshAt = Util.getMillis() + 4000;
        ClientPlayNetworking.send(new Request(selected, change, tier));
    }

    private static String label(Tier tier) {
        return I18n.get("strata.header." + tier.wire());
    }

    public int draw(GuiGraphics g, UUID id, int start, int top, int menu, int mx, int my) {
        if (id == null || !ClientPlayNetworking.canSend(Request.ID)) return menu;
        var surface = new McDrawSurface(g, Minecraft.getInstance().font);
        int labelWidth = 0;
        for (Tier tier : Tier.values()) labelWidth = Math.max(labelWidth, surface.textWidth(label(tier)));
        String adminText = I18n.get("strata.header.admin");
        layout = HeaderLayout.place(start, top, menu, labelWidth, surface.textWidth(adminText));
        if (layout == null) return menu;
        long now = Util.getMillis();
        if (!id.equals(selected) || (preview == null && now >= refreshAt)) {
            if (!id.equals(selected) || pending) state = null;
            selected = id;
            preview = null;
            send(Change.READ, Tier.NO_PLAYERS);
        }
        boolean present = state != null && state.present();
        drawSlider(surface, mx, my, present);
        drawToggle(surface, admin, adminText, layout.adminX(), layout.adminY(), mx, my,
                present && state.admin(), present && state.mayGrant(), now);
        return layout.left();
    }

    private void drawSlider(McDrawSurface s, int mx, int my, boolean present) {
        var colors = HostThemeColors.current();
        int x = layout.sliderX(), y = layout.sliderY(), mid = y + HeaderLayout.HEIGHT / 2;
        Tier current = preview != null ? preview : present ? state.tier() : null;
        boolean enabled = present && !writing && state.ceiling() != Tier.NO_PLAYERS;
        int labelColor = !enabled ? colors.textMuted() : layout.overSlider(mx, my) || preview != null
                ? colors.accent() : colors.textPrimary();
        String text = current == null ? "…" : label(current);
        s.drawText(text, x - HeaderLayout.LABEL_GAP - s.textWidth(text), y + 1, labelColor, false);
        int stop = current == null ? 0 : current.ordinal() * HeaderLayout.TRACK / 2;
        s.fillRect(x, mid - 1, HeaderLayout.TRACK, 2, colors.inputBorder());
        if (stop > 0) s.fillRect(x, mid - 1, stop, 2, enabled ? colors.accent() : colors.textMuted());
        for (int i = 0; i < 3; i++) {
            int color = present && i <= state.ceiling().ordinal() ? colors.textMuted() : colors.inputBorder();
            s.fillRect(x + i * HeaderLayout.TRACK / 2 - 1, mid - 2, 2, 4, color);
        }
        if (current != null) s.fillRect(x + stop - 3, mid - 3, 6, 6, enabled ? colors.accent() : colors.textMuted());
    }

    private static void drawToggle(McDrawSurface s, Toggle toggle, String text, int x, int y,
                                   int mx, int my, boolean on, boolean enabled, long now) {
        var colors = HostThemeColors.current();
        toggle.setBounds(x, y, HeaderLayout.WIDTH, HeaderLayout.HEIGHT);
        toggle.setEnabled(enabled);
        toggle.setOn(on);
        int color = !enabled ? colors.textMuted() : toggle.contains(mx, my) ? colors.accent() : colors.textPrimary();
        s.drawText(text, x - HeaderLayout.GAP - s.textWidth(text), y + 1, color, false);
        toggle.render(s, colors, mx, my, now);
    }

    public int statusLimit(int limit) {
        return layout == null ? limit : layout.left() - 8;
    }

    public String tip(int mx, int my) {
        if (layout == null || !(layout.overSlider(mx, my) || admin.contains(mx, my))) return null;
        if (state == null || writing) return "strata.header.wait";
        if (!state.present()) return "strata.header.offline";
        if (layout.overSlider(mx, my)) {
            Tier hovered = layout.tierAt(mx, Tier.ANY_PLAYER);
            return hovered.compareTo(state.ceiling()) > 0 ? "strata.header.limit"
                    : "strata.header." + hovered.wire() + ".tip";
        }
        return state.mayGrant() ? "strata.header.admin.tip" : "strata.header.denied";
    }

    public boolean click(UUID id, MouseButtonEvent e) {
        if (layout == null || selected == null || !selected.equals(id) || e.button() != 0) return false;
        boolean ready = !pending && state != null && state.present() && ClientPlayNetworking.canSend(Request.ID);
        if (layout.overSlider(e.x(), e.y())) {
            if (ready && layout.tierAt(e.x(), Tier.ANY_PLAYER).compareTo(state.ceiling()) <= 0)
                preview = layout.tierAt(e.x(), state.ceiling());
            return true;
        }
        if (!admin.contains(e.x(), e.y())) return false;
        if (ready && state.mayGrant()) send(state.admin() ? Change.ADMIN_OFF : Change.ADMIN_ON, state.tier());
        return true;
    }

    public boolean drag(UUID id, MouseButtonEvent e, boolean released) {
        if (preview == null || e.button() != 0) return false;
        if (layout == null || !selected.equals(id)) {
            preview = null;
            return true;
        }
        preview = layout.tierAt(e.x(), state.ceiling());
        if (released) {
            if (preview != state.tier() && ClientPlayNetworking.canSend(Request.ID)) send(Change.TIER, preview);
            preview = null;
        }
        return true;
    }
}
