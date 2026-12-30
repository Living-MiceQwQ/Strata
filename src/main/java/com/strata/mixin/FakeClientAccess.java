package com.strata.mixin;

import com.dwinovo.numen.api.entity.FakeClient;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.function.Consumer;

@Mixin(value = FakeClient.class, remap = false)
public interface FakeClientAccess {
    @Accessor("commandOutput") Consumer<Component> strata$commandOutput();
}
