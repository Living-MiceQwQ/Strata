package com.strata.api;

import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.tools.work.MoveApi;

/** Keep the native Where codec, job identity and arrival semantics for every leg. */
public final class TravelApi {
    private TravelApi() {}

    @Fn("Travel in this dimension. Give a position, column, height, block, entity or scanned cluster. "
            + "Optional distance sets the arrival radius. Omit it for exact positions or to stand beside a solid block, entity or cluster.")
    @Example("strata.move.travel({x=600,y=72,z=-100}, 2)")
    @Example("strata.move.travel({y=-54})")
    @Note("Long fixed trips compare walking, swimming, boat crossings and elytra including the final walk. "
            + "Keeps return supplies. Ground travel can dig or build with permission. A Y band keeps travel on foot.")
    @Note("While seated in a boat, travel sails towards a position or column and stays aboard at the shore. "
            + "Dismount other vehicles first. Use numen.move.cross for active portals.")
    @SeeAlso({"numen.move.cross", "numen.use.dismount", "numen.task.stop"})
    public static Job<Walked> travel(ServerCall call, MoveApi.Walk args) {
        return MoveApi.walk(call,args);
    }
}
