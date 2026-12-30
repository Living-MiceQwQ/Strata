package com.strata.mixin;

import com.strata.agent.LootWatch;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class ChestRemovalMixin {
    @Inject(method="setBlockState",at=@At("RETURN"))
    private void strata$removed(BlockPos pos, BlockState next, int flags, CallbackInfoReturnable<BlockState> ci) {
        var previous=ci.getReturnValue();
        if (previous!=null && previous.is(Blocks.CHEST) && !next.is(Blocks.CHEST)
                && ((LevelChunk)(Object)this).getLevel() instanceof ServerLevel level
                && level.getServer().isSameThread()) LootWatch.removed(level,pos);
    }
}
