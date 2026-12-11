package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskRecord;

/** Current dimension, position and temporary ownership of the body. */
public final class ModelBody {
    private String paused = "";

    private ModelBody() {}

    public static void taskOwner(NumenPlayer body, TaskRecord<?> task, Task owner, Task taskSlot) {
        ModelBody state = body.state(ModelBody.class, ModelBody::new);
        state.paused = task == null || owner == null || owner == taskSlot ? ""
                : "<body_task_pause id=\"" + task.publicId() + "\" by=\"" + NumenEvents.escape(owner.name()) + "\"/>";
    }

    public static String describe(NumenPlayer body) {
        return "<location dimension=\"" + body.level().dimension().identifier() + "\" x=\"" + body.getBlockX()
                + "\" y=\"" + body.getBlockY() + "\" z=\"" + body.getBlockZ() + "\"/>"
                + body.state(ModelBody.class, ModelBody::new).paused;
    }
}
