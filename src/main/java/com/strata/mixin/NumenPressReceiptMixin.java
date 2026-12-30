package com.strata.mixin;

import com.dwinovo.numen.act.PressReceipt;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.build.BuildStates;
import net.minecraft.core.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.*;

@Mixin(value=PressReceipt.class,remap=false)
abstract class NumenPressReceiptMixin {
    @Unique private int strata$window;
    @Unique private final List<BlockPos> strata$neighbors = new ArrayList<>();

    @Inject(method = "blockName", at = @At("HEAD"), cancellable = true)
    private static void strata$includeBlockState(BlockState state, CallbackInfoReturnable<String> ci) {
        String written = BuildStates.written(state);
        ci.setReturnValue(written.startsWith("minecraft:") ? written.substring(10) : written);
    }

    @Inject(method="<init>",at=@At("RETURN"))
    private void strata$before(NumenPlayer body,BlockPos aim, Entity target, CallbackInfo ci) {
        strata$window=body.containerMenu.containerId;
        if (aim!=null) for (var face:Direction.values()) {
            var p=aim.relative(face);
            if (body.level().hasChunkAt(p) && !body.level().getBlockState(p).is(Blocks.NETHER_PORTAL)) strata$neighbors.add(p);
        }
    }

    @Inject(method="diff",at=@At("RETURN"),cancellable=true)
    private void strata$after(NumenPlayer body, CallbackInfoReturnable<List<String>> ci) {
        var effects=new ArrayList<>(ci.getReturnValue());
        if (body.containerMenu!=body.inventoryMenu && body.containerMenu.containerId!=strata$window) {
            String menu="container";
            try {
                var key=net.minecraft.core.registries.BuiltInRegistries.MENU.getKey(body.containerMenu.getType());
                if (key!=null) menu=key.toString();
            } catch (UnsupportedOperationException ignored) { }
            effects.add("opened "+menu+" window="+body.containerMenu.containerId);
        }
        for (var p:strata$neighbors) if (body.level().hasChunkAt(p) && body.level().getBlockState(p).is(Blocks.NETHER_PORTAL)) {
            effects.add("activated portal at "+p.toShortString());
            break;
        }
        ci.setReturnValue(effects);
    }
}
