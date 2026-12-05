package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

/**
 * Strata's single body port.
 *
 * <p>Every controller (task, reflex, scripted probe) acts through this interface and
 * nothing else: movement, look, attacks, digging, item use, hotbar selection, a
 * mandatory {@link #stopAll()} and a read-only snapshot. That keeps "who owns the body
 * this tick" a Numen scheduling question while "how an action is expressed" stays
 * Strata's.
 *
 * <p>Implementations must be called on the server main thread only; the Numen-backed
 * port enforces that.
 */
public interface BodyPort {

    /** Replace the movement intent for this tick. Calling {@link MoveIntent#idle()} stops it. */
    void move(MoveIntent intent);

    /** Turn the head towards a world point. */
    void lookAt(Vec3 point);

    /** Attack the entity with one left click, looking at it first. */
    BodyAction attack(Entity target);

    /** Dig the given block, looking at it first. */
    BodyAction dig(BlockPos pos);

    /** Right-click with whatever is under the crosshair (falling through to held item). */
    BodyAction use();

    /** Right-click in air with the held item. This is the input used for food, bows and shields. */
    default BodyAction useItem() {
        return use();
    }

    /** Put an item in the main hand or offhand without using it. */
    default BodyAction holdItem(Item item, boolean offhand) {
        return BodyAction.serverRefused("item holding is not supported by this body backend");
    }

    /** Release only the ongoing item use while keeping movement intent intact. */
    default void releaseUse() {
        stopAll();
    }

    /** Select a hotbar slot (0-8). */
    BodyAction selectHotbar(int slot);

    /**
     * Release every input this port could have left behind: movement keys, mouse buttons,
     * ongoing digging and ongoing item use. Idempotent, and safe to call when nothing is
     * held.
     */
    void stopAll();

    /** A read-only snapshot of the body right now. */
    BodyFacts facts();
}
