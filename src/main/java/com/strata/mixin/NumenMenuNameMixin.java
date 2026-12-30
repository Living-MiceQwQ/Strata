package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.tools.GuiOps;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=GuiOps.class,remap=false)
abstract class NumenMenuNameMixin {
    @ModifyExpressionValue(method="window",at=@At(value="INVOKE",target="Ljava/lang/Class;getSimpleName()Ljava/lang/String;"))
    private static String strata$menu(String name, NumenPlayer body) {
        if (!name.startsWith("class_")) return name;
        try {
            var id=BuiltInRegistries.MENU.getKey(body.containerMenu.getType());
            if (id!=null) return id.toString();
        } catch (UnsupportedOperationException ignored) { }
        return "container";
    }
}
