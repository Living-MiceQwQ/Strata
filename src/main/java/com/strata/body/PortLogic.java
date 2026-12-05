package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

/**
 * The behaviour every {@link BodyPort} shares, independent of how the body is driven.
 *
 * <p>All entry points check the server thread first; {@link #stopAll()} always releases
 * movement before the mouse, so an interrupted dig never leaves a held key behind.
 */
public final class PortLogic implements BodyPort {

    private final PortBackend backend;

    public PortLogic(PortBackend backend) {
        this.backend = backend;
    }

    @Override
    public void move(MoveIntent intent) {
        backend.assertOnServerThread();
        backend.applyMovement(intent == null ? MoveIntent.IDLE : intent);
    }

    @Override
    public void lookAt(Vec3 point) {
        backend.assertOnServerThread();
        backend.lookAt(point);
    }

    @Override
    public BodyAction attack(Entity target) {
        backend.assertOnServerThread();
        return backend.attack(target);
    }

    @Override
    public BodyAction dig(BlockPos pos) {
        backend.assertOnServerThread();
        return backend.dig(pos);
    }

    @Override
    public BodyAction use() {
        backend.assertOnServerThread();
        return backend.use();
    }

    @Override
    public BodyAction useItem() {
        backend.assertOnServerThread();
        return backend.useItem();
    }

    @Override
    public BodyAction holdItem(Item item, boolean offhand) {
        backend.assertOnServerThread();
        return backend.holdItem(item, offhand);
    }

    @Override
    public void releaseUse() {
        backend.assertOnServerThread();
        backend.releaseUse();
    }

    @Override
    public BodyAction selectHotbar(int slot) {
        backend.assertOnServerThread();
        return backend.selectHotbar(slot);
    }

    @Override
    public void stopAll() {
        backend.assertOnServerThread();
        // Keys first: releasing the mouse while still pressing a movement key would let
        // the body keep walking away from the dig it just abandoned.
        backend.releaseMovement();
        backend.releaseMouse();
    }

    @Override
    public BodyFacts facts() {
        backend.assertOnServerThread();
        return backend.facts();
    }
}
