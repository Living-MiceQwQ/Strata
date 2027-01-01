package com.strata.tactics;

import com.strata.mixin.VexSwordPvpAccess;
import vexbot.bot.ai.SwordPvpController;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Vex 3.4.24 package-private states. Bind once, with no reflective search or mutation in the tick loop. */
final class NativeSignals {
    private NativeSignals() {}

    private static final MethodHandle DOUBLE = read("doublePop", "active()");
    private static final MethodHandle SWAP = read("spearMaceSwap", "active()");
    private static final MethodHandle GROUND = read("spearGround", "active()");
    private static final MethodHandle BRACE = read("spearBrace", "active()");
    private static final MethodHandle TOTEM = read("maceTotemGuard", "isHolding()");
    private static final MethodHandle CUT = read("webBreaker", "cutting()");
    private static final MethodHandle ESCAPE = read("cobwebEscapeController", "escaping");
    private static final MethodHandle MINE = read("cobwebEscapeController", "mining");
    private static final MethodHandle COLLECT = read("waterBucketClutchController", "collectingClutch");
    private static final MethodHandle PICKUP = read("waterBucketClutchController", "pickingUp");
    private static final MethodHandle JUMP = read("jumpPlaceController", "active");
    private static final MethodHandle REACH = read("swapTechniques", "spearOutTicks");
    private static final MethodHandle BOAT = read("boatTravelController", "phase");
    private static final MethodHandle RAID = read("shulkerRaidController", "phase");
    private static final MethodHandle RESTOCK = read("restockController", "phase");
    private static final MethodHandle ORBITAL = read("orbitalStrikeController", "phase");

    private static MethodHandle read(String field, String member) {
        try {
            var root = SwordPvpController.class;
            var controller = root.getDeclaredField(field);
            var type = controller.getType();
            var access = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
            var getter = member.endsWith("()")
                    ? access.findVirtual(type, member.substring(0, member.length()-2), MethodType.methodType(boolean.class))
                    : access.unreflectGetter(type.getDeclaredField(member));
            var owner = MethodHandles.privateLookupIn(root, MethodHandles.lookup()).unreflectGetter(controller);
            return MethodHandles.filterReturnValue(owner, getter)
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (ReflectiveOperationException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private static Object value(MethodHandle getter, Object ai) {
        try {
            return getter.invokeExact(ai);
        } catch (Throwable ex) {
            throw new IllegalStateException("Cannot sample Vex controller", ex);
        }
    }

    private static boolean on(MethodHandle getter, Object ai) {
        return (boolean) value(getter, ai);
    }

    private static String phase(MethodHandle getter, Object ai) {
        var state = (Enum<?>) value(getter, ai);
        return state == null ? "IDLE" : state.name();
    }

    static boolean combo(VexSwordPvpAccess ai) {
        return on(DOUBLE, ai) || on(SWAP, ai) || switch (phase(ORBITAL, ai)) {
            case "CASTING", "CONFIRM" -> true;
            default -> false;
        };
    }

    static boolean web(VexSwordPvpAccess ai) {
        return on(CUT, ai) || on(MINE, ai) || on(ESCAPE, ai);
    }

    static boolean recovery(VexSwordPvpAccess ai) {
        return on(COLLECT, ai) || on(PICKUP, ai) || recovering(
                phase(RESTOCK, ai), phase(RAID, ai), phase(BOAT, ai));
    }

    static boolean recovering(String restock, String raid, String boat) {
        return switch (restock) {
            case "PLACE_ENDER", "TAKE_SHULKER", "PLACE", "OPEN", "MINE", "COLLECT",
                    "STOW_SHULKER", "MINE_ENDER" -> true;
            default -> false;
        } || raid.equals("MINE") || raid.equals("COLLECT")
                || switch (boat) {
                    case "PLACE", "MOUNT", "BREAK", "PICKUP" -> true;
                    default -> false;
                };
    }

    static boolean maneuver(VexSwordPvpAccess ai) {
        return on(GROUND, ai) || on(BRACE, ai) || on(TOTEM, ai) || on(JUMP, ai) || (int)value(REACH, ai) > 0;
    }
}
