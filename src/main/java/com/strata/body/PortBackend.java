package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

/**
 * The thin platform seam under {@link PortLogic}.
 *
 * <p>It exists so the port's stop/release logic is testable without a Minecraft server:
 * the Numen-backed backend is the only real implementation, the tests use a fake.
 */
public interface PortBackend {

    /** Throws if the caller is not on the server main thread. */
    void assertOnServerThread();

    void applyMovement(MoveIntent intent);

    void lookAt(Vec3 point);

    BodyAction attack(Entity target);

    BodyAction dig(BlockPos pos);

    BodyAction use();

    default BodyAction useItem() {
        return use();
    }

    default BodyAction holdItem(Item item, boolean offhand) {
        return BodyAction.serverRefused("item holding is not supported by this backend");
    }

    BodyAction selectHotbar(int slot);

    void releaseMovement();

    void releaseMouse();

    default void releaseUse() {
        releaseMouse();
    }

    BodyFacts facts();
}
