package com.strata.mixin;

import com.dwinovo.numen.api.mcp.server.ExternalHost;
import com.dwinovo.numen.mcp.server.McpHost;
import com.dwinovo.numen.mcp.server.McpToken;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(value=ExternalHost.class,remap=false)
abstract class NumenControlMixin {
    @Inject(method="tools",at=@At("RETURN"),cancellable=true)
    private void strata$tools(McpToken who,CallbackInfoReturnable<List<McpHost.ToolInfo>> ci) {
        if (who.role()==McpToken.Role.CHANNEL) return;
        var tools=new ArrayList<>(ci.getReturnValue());
        tools.add(new McpHost.ToolInfo("control","Control companion",
                "Read status without consuming events. Cancel by current program ID or idle program's task ID. Park stops work until resume. No Lua.",
                """
                {"type":"object","required":["companion","action"],"properties":{"companion":{"type":"string"},
                "action":{"type":"string","enum":["status","cancel","park","resume"]},"id":{"type":"string"}},"additionalProperties":false}
                """,new McpHost.Hints(false,true,false,false)));
        ci.setReturnValue(tools);
    }
}
