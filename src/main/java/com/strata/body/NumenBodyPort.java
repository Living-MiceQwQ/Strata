package com.strata.body;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.world.item.Item;

/**
 * A {@link BodyPort} over one Numen companion body.
 *
 * <p>Nothing outside this package touches Numen body classes directly; everything else
 * asks for a port.
 */
public final class NumenBodyPort implements BodyPort {

    private final PortLogic logic;

    private NumenBodyPort(NumenPlayer body) {
        this.logic = new PortLogic(new NumenBodyBackend(body));
    }

    public static NumenBodyPort of(NumenPlayer body) {
        return new NumenBodyPort(body);
    }

    @Override
    public void move(MoveIntent intent) {
        logic.move(intent);
    }

    @Override
    public void lookAt(net.minecraft.world.phys.Vec3 point) {
        logic.lookAt(point);
    }

    @Override
    public BodyAction attack(net.minecraft.world.entity.Entity target) {
        return logic.attack(target);
    }

    @Override
    public BodyAction dig(net.minecraft.core.BlockPos pos) {
        return logic.dig(pos);
    }

    @Override
    public BodyAction use() {
        return logic.use();
    }

    @Override
    public BodyAction useItem() {
        return logic.useItem();
    }

    @Override
    public BodyAction holdItem(Item item, boolean offhand) {
        return logic.holdItem(item, offhand);
    }

    @Override
    public void releaseUse() {
        logic.releaseUse();
    }

    @Override
    public BodyAction selectHotbar(int slot) {
        return logic.selectHotbar(slot);
    }

    @Override
    public void stopAll() {
        logic.stopAll();
    }

    @Override
    public BodyFacts facts() {
        return logic.facts();
    }
}
