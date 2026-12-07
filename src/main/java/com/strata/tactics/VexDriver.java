package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.body.BodyAction;
import com.strata.body.BodyPorts;
import com.strata.mixin.VexSwordPvpAccess;
import net.minecraft.world.entity.LivingEntity;
import vexbot.bot.ai.SwordPvpController;
import vexbot.march.TeamMine;
import vexbot.wander.WanderAreas;

/** Runs one Vex controller and its action pack while the calling Numen task owns the body. */
public final class VexDriver {

    private final NumenPlayer body;
    private SwordPvpController controller;
    private VexBodyControl control;
    private boolean stopping;

    private static final class Ownership {
        private VexDriver driver;
    }

    public VexDriver(NumenPlayer body) {
        this.body = body;
    }

    LivingEntity selectThreat() {
        return VexTargeting.select(body, (VexSwordPvpAccess) controller());
    }

    public BodyAction tick(LivingEntity target) {
        return run(target, () -> controller().tick());
    }

    public BodyAction tickOrders(Runnable beforeTick) {
        return run(null, true, null, null, () -> {
            beforeTick.run();
            controller().tick();
        });
    }

    public BodyAction run(LivingEntity target, Runnable action) {
        return run(target, false, null, null, action);
    }

    public BodyAction run(TeamMine.Job mining, WanderAreas.Area area, Runnable action) {
        return run(null, false, mining, area, action);
    }

    private BodyAction run(LivingEntity target, boolean orders, TeamMine.Job mining, WanderAreas.Area area,
                           Runnable action) {
        if (control == null) {
            control = new VexBodyControl(body, BodyPorts.of(body));
        }
        ownership(body).driver = this;
        try {
            control.run(target, orders, mining, area, () -> {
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

    public VexSwordPvpAccess nativeActions() {
        return (VexSwordPvpAccess) controller();
    }

    private SwordPvpController controller() {
        if (controller == null) {
            controller = new SwordPvpController(body, body.level().getServer());
        }
        return controller;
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
            if (ownership(body).driver == this) {
                ownership(body).driver = null;
            }
            control = null;
            controller = null;
            stopping = false;
        }
    }

    public static void releaseBody(NumenPlayer body) {
        VexDriver driver = ownership(body).driver;
        if (driver != null) {
            driver.stop();
        }
    }

    private static Ownership ownership(NumenPlayer body) {
        return body.state(Ownership.class, Ownership::new);
    }
}
