package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.TaskRecord;

public final class VexOrderRecord extends TaskRecord<VexOrderTask.Outcome> {

    private final VexOrder order;

    public VexOrderRecord(ServerCall call, VexOrder order, int budgetTicks) {
        super(call, call.her().level().getGameTime() + budgetTicks);
        this.order = order;
    }

    private VexOrderRecord(String name, long deadline, VexOrder order) {
        super(name, "strata", deadline);
        this.order = order;
    }

    public static VexOrderRecord skirmish(NumenPlayer body, int seconds) {
        int duration = seconds * 20;
        return new VexOrderRecord("strata_skirmish", body.level().getGameTime() + duration + 20,
                new VexOrder.Skirmish(duration));
    }

    VexOrder order() {
        return order;
    }
}
