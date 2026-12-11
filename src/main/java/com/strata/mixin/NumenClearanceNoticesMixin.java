package com.strata.mixin;

import com.dwinovo.numen.api.task.TaskRecord;
import com.strata.navigation.ClearanceNotices;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.HashSet;
import java.util.Set;

@Mixin(value = TaskRecord.class, remap = false)
abstract class NumenClearanceNoticesMixin implements ClearanceNotices {
    @Unique private Set<Block> strata$clearanceShortages;

    @Override
    public boolean strata$firstToolShortage(Block block) {
        if (strata$clearanceShortages == null) {
            strata$clearanceShortages = new HashSet<>();
        }
        return strata$clearanceShortages.add(block);
    }
}
