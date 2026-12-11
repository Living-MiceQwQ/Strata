package com.strata.navigation;

import net.minecraft.world.level.block.Block;

/** The tool shortages already reported by a running task. */
public interface ClearanceNotices {
    boolean strata$firstToolShortage(Block block);
}
