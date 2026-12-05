package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/** Shared fake body port for unit tests: records stops, otherwise does nothing. */
public final class RecordingBodyPort implements BodyPort {

    public int stops;

    @Override
    public void move(MoveIntent intent) {}

    @Override
    public void lookAt(Vec3 point) {}

    @Override
    public BodyAction attack(Entity target) {
        return BodyAction.done("hit");
    }

    @Override
    public BodyAction dig(BlockPos pos) {
        return BodyAction.done("dug");
    }

    @Override
    public BodyAction use() {
        return BodyAction.done("used");
    }

    @Override
    public BodyAction useItem() {
        return BodyAction.done("used item");
    }

    @Override
    public BodyAction holdItem(Item item, boolean offhand) {
        return BodyAction.done("held item");
    }

    @Override
    public void releaseUse() {}

    @Override
    public BodyAction selectHotbar(int slot) {
        return BodyAction.done("selected");
    }

    @Override
    public void stopAll() {
        stops++;
    }

    @Override
    public BodyFacts facts() {
        return new BodyFacts(Vec3.ZERO, 0f, 0f, true, false, 20f, 20, 0, false, false, "empty", Set.of());
    }
}
