package com.strata.mixin;

import com.dwinovo.numen.api.client.screen.NumenScreen;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.agent.AgentSettings;
import com.strata.client.ChatSwitches;
import com.strata.client.StrataClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.UUID;

@Mixin(value = NumenScreen.class, remap = false)
public abstract class NumenChatHeaderMixin implements StrataClient.Host {
    @Shadow private int left;
    @Shadow private int top;
    @Shadow protected abstract UUID solo();
    @Shadow protected abstract boolean overlayOpen();
    @Shadow protected abstract boolean modalOpen();
    @Shadow protected abstract void tip(List<Component> lines, int x, int y);
    @Unique private final ChatSwitches strata$switches = new ChatSwitches();

    @Override public void strata$receive(AgentSettings.State state) { strata$switches.receive(state); }

    @Inject(method = "renderInner", at = @At("HEAD"))
    private void strata$reset(CallbackInfo ci) { strata$switches.beginFrame(); }

    // Only reduce the right limit for name/persona clipping. The menu keeps its actual hitbox.
    @ModifyExpressionValue(method = "renderInner", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lcom/dwinovo/numen/api/client/screen/NumenScreen;moreX:I", ordinal = 1))
    private int strata$header(int menu, GuiGraphics g, int mx, int my, float partial) {
        int limit = strata$switches.draw(g, solo(), left + 8, top, menu, mx, my);
        String hint = strata$switches.tip(mx, my);
        if (hint != null && !overlayOpen()) tip(List.of(Component.translatable(hint)), mx, my);
        return limit;
    }

    @ModifyVariable(method = "renderStatusText", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private int strata$statusLimit(int limit) { return strata$switches.statusLimit(limit); }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void strata$drag(MouseButtonEvent e, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        if (strata$switches.drag(overlayOpen() || modalOpen() ? null : solo(), e, false)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void strata$release(MouseButtonEvent e, CallbackInfoReturnable<Boolean> cir) {
        if (strata$switches.drag(overlayOpen() || modalOpen() ? null : solo(), e, true)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseClickedInner", at = @At("HEAD"), cancellable = true)
    private void strata$click(MouseButtonEvent event, boolean twice, CallbackInfoReturnable<Boolean> cir) {
        if (!overlayOpen() && !modalOpen() && strata$switches.click(solo(), event)) cir.setReturnValue(true);
    }
}
