package com.strata.tactics;

import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.TaskRecord;

public final class VexOrderRecord extends TaskRecord<VexOrderTask.Outcome> {

    private final VexOrder order;

    public VexOrderRecord(ServerCall call, VexOrder order, int budgetTicks) {
        super(call, call.her().level().getGameTime() + budgetTicks);
        this.order = order;
    }

    VexOrder order() {
        return order;
    }
}
