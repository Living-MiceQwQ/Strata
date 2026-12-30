package com.strata.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "com.dwinovo.numen.task.locate.LocateStructureCompanionTask", remap = false)
abstract class StructureCheckMixin {
    @ModifyVariable(method = "checkCandidate", at = @At("STORE"), ordinal = 0)
    private StructureCheckResult strata$verify(StructureCheckResult result,
            @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) ChunkPos pos,
            @Local Structure structure) {
        if (result != StructureCheckResult.CHUNK_LOAD_NEEDED) return result;
        var chunk = level.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_STARTS);
        var start = chunk.getStartForStructure(structure);
        return start != null && start.isValid() ? StructureCheckResult.START_PRESENT
                : StructureCheckResult.START_NOT_PRESENT;
    }
}
