package com.strata.navigation;

import com.dwinovo.numen.pathing.drive.Blockage;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Constructs Numen's package-private replan result. */
public final class NumenBlockedEdit {
    private static final MethodHandle RESULT = constructor();

    private NumenBlockedEdit() {}

    private static MethodHandle constructor() {
        try {
            Class<?> blocked = Class.forName("com.dwinovo.numen.pathing.drive.Beat$Blocked");
            return MethodHandles.privateLookupIn(blocked, MethodHandles.lookup())
                    .findConstructor(blocked, MethodType.methodType(void.class, Blockage.class))
                    .asType(MethodType.methodType(Object.class, Blockage.class));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Numen path blockage result is unavailable", error);
        }
    }

    public static Object of(Blockage blockage) {
        try {
            return (Object) RESULT.invokeExact(blockage);
        } catch (Throwable error) {
            throw new IllegalStateException("Could not stop an unsafe path edit", error);
        }
    }
}
