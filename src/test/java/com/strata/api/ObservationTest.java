package com.strata.api;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ObservationTest {
    @Test void checkedCoordinatesKeepOriginsAcrossBatchNormalization() {
        var fresh = Map.of("dimension","minecraft:overworld","observed_epoch","now");
        var old = Map.of("pos",Map.of("observed_epoch","then"));
        var batch = Observation.source(List.of(fresh, old, fresh));
        assertTrue(Observation.stale(batch, "minecraft:overworld","now",0));
        assertTrue(Observation.stale(Observation.source(fresh),"minecraft:the_nether","now",0));
        assertFalse(Observation.stale(Observation.source(fresh),"minecraft:overworld","now",0));
        assertFalse(Observation.stale(Observation.source(Map.of("x",1,"y",2,"z",3)), "minecraft:the_end","now",0));
    }

    @Test void sortsBlockClustersNearestFirstAndIdentifiesFluids() {
        var arr = new com.google.gson.JsonArray();
        arr.add(clusterJson(20, 0, 0));
        arr.add(clusterJson(3, 0, 0));
        arr.add(clusterJson(10, 0, 0));
        var sorted = Observation.sortClustersNearestFirst(arr, 0.5, 0.5, 0.5);
        assertEquals(3, sorted.get(0).getAsJsonObject().getAsJsonObject("nearest").getAsJsonObject("pos").get("x").getAsInt());
        assertEquals(10, sorted.get(1).getAsJsonObject().getAsJsonObject("nearest").getAsJsonObject("pos").get("x").getAsInt());
        assertEquals(20, sorted.get(2).getAsJsonObject().getAsJsonObject("nearest").getAsJsonObject("pos").get("x").getAsInt());
        assertTrue(Observation.isFluidName("minecraft:water"));
        assertTrue(Observation.isFluidName("lava"));
        assertFalse(Observation.isFluidName("minecraft:stone"));
    }

    private static com.google.gson.JsonObject clusterJson(int x, int y, int z) {
        var pos = new com.google.gson.JsonObject();
        pos.addProperty("x", x);
        pos.addProperty("y", y);
        pos.addProperty("z", z);
        var nearest = new com.google.gson.JsonObject();
        nearest.add("pos", pos);
        var obj = new com.google.gson.JsonObject();
        obj.add("blocks", new com.google.gson.JsonArray());
        obj.add("nearest", nearest);
        return obj;
    }
}
