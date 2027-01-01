package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.body.BodyAction;
import com.strata.body.BodyPorts;
import com.strata.mixin.VexSwordPvpAccess;
import net.minecraft.world.entity.LivingEntity;
import vexbot.bot.ai.SwordPvpController;

/** Runs one Vex controller and its action pack while the calling Numen task owns the body. */
public final class VexDriver {

    private final NumenPlayer body;
    private final boolean standby;
    private SwordPvpController controller;
    private VexBodyControl control;
    private boolean stopping;

    private static final class Ownership {
        private VexDriver driver;
    }

    public VexDriver(NumenPlayer body) {
        this(body, false);
    }

    VexDriver(NumenPlayer body, boolean standby) {
        this.body = body;
        this.standby = standby;
    }

    LivingEntity selectThreat() {
        return VexTargeting.select(body, (VexSwordPvpAccess) controller());
    }

    public BodyAction tick(LivingEntity target) {
        return run(target, () -> controller().tick());
    }

    public BodyAction tickOrders(Runnable beforeTick) {
        return run(null, true, () -> {
            beforeTick.run();
            controller().tick();
        });
    }

    public BodyAction run(LivingEntity target, Runnable action) {
        return run(target, false, action);
    }

    private BodyAction run(LivingEntity target, boolean orders, Runnable action) {
        if (!body.isAlive()) return BodyAction.serverRefused("Companion is no longer alive");
        if (control == null) {
            control = new VexBodyControl(body, BodyPorts.of(body));
        }
        ownership(body).driver = this;
        try {
            control.run(target, orders, () -> {
                if (target == null || control.allowAttack(target)) {
                    action.run();
                }
            });
            return control.refusal() == null ? BodyAction.done("Vex tick completed") : control.refusal();
        } catch (RuntimeException failure) {
            StrataMod.LOG.error("[strata-vex] native tick failed for {}", body.getScoreboardName(), failure);
            return BodyAction.serverRefused("Vex " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
        } finally {
            if (stopping) {
                stop();
            }
        }
    }

    void healDuringRetreat(LivingEntity target) {
        if (control == null) {
            control = new VexBodyControl(body, BodyPorts.of(body));
        }
        try {
            control.runHands(target, () -> nativeActions().strata$healing().tick(true, target, false));
        } catch (RuntimeException failure) {
            StrataMod.LOG.error("[strata-vex] retreat healing failed for {}", body.getScoreboardName(), failure);
        }
    }

    public VexSwordPvpAccess nativeActions() {
        return (VexSwordPvpAccess) controller();
    }

    private SwordPvpController controller() {
        if (controller == null) {
            controller = new SwordPvpController(body, body.level().getServer());
        }
        return controller;
    }

    void retire() {
        try {
            if (control != null && controller != null) {
                control.runHands(null, controller::shutdown);
            }
        } catch (RuntimeException failure) {
            StrataMod.LOG.error("[strata-vex] native cleanup failed for {}", body.getScoreboardName(), failure);
        } finally {
            discard();
        }
    }

    public void stop() {
        if (control != null && VexBodyControl.active() == control) {
            stopping = true;
            return;
        }
        try {
            if (control != null) {
                control.release(() -> {
                    if (controller != null) {
                        controller.shutdown();
                    }
                });
            }
        } catch (RuntimeException failure) {
            StrataMod.LOG.error("[strata-vex] native cleanup failed for {}", body.getScoreboardName(), failure);
        } finally {
            discard();
        }
    }

    private void discard() {
        if (ownership(body).driver == this) {
            ownership(body).driver = null;
        }
        control = null;
        controller = null;
        stopping = false;
    }

    public static void releaseBody(NumenPlayer body) {
        VexDriver driver = ownership(body).driver;
        if (driver != null) {
            driver.stop();
        }
    }

    public static boolean fightingOrder(NumenPlayer body) {
        var driver = ownership(body).driver;
        return driver != null && !driver.standby && driver.control != null && driver.control.fightingOrder();
    }

    /** A brief opportunity for an actual airborne technique. A busy flag alone cannot prove recovery. */
    public static boolean recovering(NumenPlayer body) {
        var driver = ownership(body).driver;
        if (driver == null || driver.controller == null) return false;
        var ai = driver.nativeActions();
        return ai.strata$enderPearl().isThrowPending() || ai.strata$pearlCatch().isExecuting()
                || ai.strata$windBurstElytra().isExecuting() || ai.strata$elytraMace().isExecuting()
                || ai.strata$rocketlessElytra().isExecuting() || ai.strata$mace().isExecuting()
                || ai.strata$spearMace().isExecuting() || ai.strata$tridentMace().isExecuting()
                || ai.strata$riptideChase().isExecuting() || ai.strata$elytraSpear().isExecuting();
    }

    NativeAction action() {
        return controller == null ? NativeAction.NONE : NativeAction.current(body, nativeActions());
    }

    public static boolean isStandbyOwner(NumenPlayer body) {
        VexDriver driver = ownership(body).driver;
        return driver != null && driver.standby;
    }

    private static Ownership ownership(NumenPlayer body) {
        return body.state(Ownership.class, Ownership::new);
    }
}
