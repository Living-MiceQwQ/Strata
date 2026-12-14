package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.JsonlJournal;
import com.dwinovo.numen.api.store.Io;
import com.strata.agent.JournalHealth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = JsonlJournal.class, remap = false)
abstract class NumenJournalMixin implements JournalHealth {
    @Unique private Monitor strata$monitor;

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/store/AppendLog;<init>(Ljava/nio/file/Path;Lcom/dwinovo/numen/api/store/AppendLog$Format;Lcom/dwinovo/numen/api/store/Io;)V"), index = 2)
    private Io strata$observe(Io io) {
        strata$monitor = new Monitor();
        return strata$monitor.observe(io);
    }

    @Override public boolean strata$writeFailed() {
        return strata$monitor.blocked();
    }
}
