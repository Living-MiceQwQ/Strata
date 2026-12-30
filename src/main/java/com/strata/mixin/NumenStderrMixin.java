package com.strata.mixin;

import com.strata.api.WorkLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(targets="com.dwinovo.numen.script.Stderr",remap=false)
abstract class NumenStderrMixin {
    @ModifyVariable(method="write",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private String strata$publicName(String function) {
        return WorkLuaEntries.helpName(function);
    }
}
