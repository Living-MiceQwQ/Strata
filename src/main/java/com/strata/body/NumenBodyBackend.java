package com.strata.body;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The real backend: drives a Numen companion through its public body port.
 *
 * <p>Destructive actions go through {@link Mouse}, which asks Numen's permission layer at
 * the moment of acting. Movement and look are plain controls and do not need permission.
 */
final class NumenBodyBackend implements PortBackend {

    private final NumenPlayer body;

    NumenBodyBackend(NumenPlayer body) {
        this.body = body;
    }

    @Override
    public void assertOnServerThread() {
        if (!(body.level() instanceof ServerLevel level)) {
            throw new IllegalStateException("Strata body port used outside a server level");
        }
        MinecraftServer server = level.getServer();
        if (!server.isSameThread()) {
            throw new IllegalStateException("Strata body port must be used on the server main thread, was "
                    + Thread.currentThread().getName());
        }
    }

    @Override
    public void applyMovement(MoveIntent intent) {
        Controls keys = body.controls();
        keys.set(Controls.Key.FORWARD, intent.forward());
        keys.set(Controls.Key.BACK, intent.back());
        keys.set(Controls.Key.LEFT, intent.left());
        keys.set(Controls.Key.RIGHT, intent.right());
        keys.set(Controls.Key.JUMP, intent.jump());
        keys.set(Controls.Key.SNEAK, intent.sneak());
        keys.set(Controls.Key.SPRINT, intent.sprint());
    }

    @Override
    public void lookAt(Vec3 point) {
        if (point != null) {
            body.look().at(point);
        }
    }

    @Override
    public BodyAction attack(Entity target) {
        if (target == null) {
            return BodyAction.missed("no target");
        }
        body.look().atNearest(target.getBoundingBox());
        if (!(body.mouse().pick() instanceof EntityHitResult hit) || hit.getEntity() != target) {
            return BodyAction.missed("crosshair is not on " + target.getName().getString());
        }
        return switch (body.mouse().attack()) {
            case Mouse.Blow.Landed landed -> BodyAction.done("hit " + landed.target().getName().getString());
            case Mouse.Blow.Refused refused -> refusal(refused.reason());
            case Mouse.Blow.Missed missed -> BodyAction.missed("crosshair is not on " + target.getName().getString());
        };
    }

    @Override
    public BodyAction dig(BlockPos pos) {
        if (pos == null) {
            return BodyAction.missed("no block");
        }
        Vec3 aim = body.look().point(pos);
        if (aim == null) {
            return BodyAction.missed("cannot see " + pos.toShortString());
        }
        body.look().at(aim);
        if (body.mouse().on(pos) == null) {
            return BodyAction.missed("crosshair is not on " + pos.toShortString());
        }
        return switch (body.mouse().dig()) {
            case Mouse.Strike.Broke broke -> BodyAction.done("broke " + broke.pos().toShortString());
            case Mouse.Strike.Refused refused -> refusal(refused.reason());
            case Mouse.Strike.Missed missed -> BodyAction.missed("crosshair is not on " + pos.toShortString());
            case Mouse.Strike.Swinging swinging -> BodyAction.progress(
                    swinging.pressed() ? "digging " + pos.toShortString() : "waiting to dig " + pos.toShortString());
        };
    }

    @Override
    public BodyAction use() {
        return switch (body.mouse().use()) {
            case Mouse.Use.Pressed pressed -> BodyAction.done(
                    pressed.opened() ? "opened a menu" : "used " + pressed.hit().getType().name().toLowerCase());
            case Mouse.Use.Refused refused -> refusal(refused.reason());
            case Mouse.Use.Waiting waiting -> BodyAction.progress("use is on cooldown or digging");
        };
    }

    @Override
    public BodyAction useItem() {
        return switch (body.mouse().useItem()) {
            case Mouse.Use.Pressed pressed -> BodyAction.done(
                    pressed.opened() ? "opened a menu" : "used held item");
            case Mouse.Use.Refused refused -> refusal(refused.reason());
            case Mouse.Use.Waiting waiting -> BodyAction.progress("item use is on cooldown or digging");
        };
    }

    @Override
    public BodyAction holdItem(Item item, boolean offhand) {
        if (item == null) {
            return BodyAction.missed("no item");
        }
        Hotbar.Grip grip = body.hotbar().grip(item);
        if (!grip.ready()) {
            return BodyAction.missed("item is not in the inventory");
        }
        if (!offhand || body.getOffhandItem().is(item)) {
            return BodyAction.done("held " + BuiltInRegistries.ITEM.getKey(item));
        }
        java.util.Optional<com.dwinovo.numen.api.entity.BodyAction> swapped = body.hotbar().hold(Hotbar.OFFHAND);
        if (swapped.isEmpty()) {
            return BodyAction.done("held " + BuiltInRegistries.ITEM.getKey(item) + " in the offhand");
        }
        return BodyAction.done("held " + BuiltInRegistries.ITEM.getKey(item) + " in the offhand");
    }

    @Override
    public BodyAction selectHotbar(int slot) {
        if (slot < 0 || slot > 8) {
            return BodyAction.denied("hotbar slot " + slot + " is outside 0-8");
        }
        java.util.Optional<com.dwinovo.numen.api.entity.BodyAction> held = body.hotbar().hold(slot);
        if (held.isEmpty()) {
            return BodyAction.done("slot " + slot + " was already selected or is empty");
        }
        var action = held.get();
        String detail = action instanceof com.dwinovo.numen.api.entity.BodyAction.Held h
                ? "held " + stackName(h.stack()) + " from " + h.from() + " to " + h.to()
                : "conjured into slot " + slot;
        return BodyAction.done(detail);
    }

    @Override
    public void releaseMovement() {
        body.controls().releaseAll();
    }

    @Override
    public void releaseMouse() {
        body.mouse().releaseAll();
    }

    @Override
    public void releaseUse() {
        body.mouse().stopUse();
    }

    @Override
    public BodyFacts facts() {
        ItemStack main = body.getMainHandItem();
        return new BodyFacts(
                body.position(),
                body.getYRot(),
                body.getXRot(),
                body.onGround(),
                body.isInWater(),
                body.getHealth(),
                body.getFoodData().getFoodLevel(),
                body.getInventory().getSelectedSlot(),
                body.isUsingItem(),
                body.mouse().digging(),
                main.isEmpty() ? "empty" : stackName(main),
                heldKeys());
    }

    private java.util.Set<String> heldKeys() {
        java.util.Set<String> held = new java.util.TreeSet<>();
        for (Controls.Key key : Controls.Key.values()) {
            if (body.controls().held(key)) {
                held.add(key.name());
            }
        }
        return held;
    }

    private static BodyAction refusal(Mouse.Refusal refusal) {
        return switch (refusal) {
            case Mouse.Refusal.Denied denied -> BodyAction.denied(reason(denied));
            case Mouse.Refusal.Asks asks -> BodyAction.needsConsent(reason(asks));
            case Mouse.Refusal.Server server -> BodyAction.serverRefused("the server refused the action");
        };
    }

    private static String reason(Mouse.Refusal refusal) {
        var verdict = refusal.verdict();
        if (verdict == null) {
            return "the permission layer refused the action";
        }
        String reason = verdict.reason();
        return reason == null || reason.isBlank() ? "the permission layer refused the action" : reason;
    }

    private static String stackName(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
