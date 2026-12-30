package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskRecord;

/** Current dimension, position and temporary ownership of the body. */
public final class ModelBody {
    private String paused = "";

    private ModelBody() {}

    private static String worn(NumenPlayer body,net.minecraft.world.entity.EquipmentSlot slot) {
        var item=body.getItemBySlot(slot);
        return item.isEmpty()?"-":net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem()).toString()
                +(item.isDamageableItem()?" "+(item.getMaxDamage()-item.getDamageValue())+"/"+item.getMaxDamage():"");
    }

    static String equipment(NumenPlayer body) {
        return "<equipment head=\"" + worn(body,net.minecraft.world.entity.EquipmentSlot.HEAD)
                + "\" chest=\"" + worn(body,net.minecraft.world.entity.EquipmentSlot.CHEST)
                + "\" legs=\"" + worn(body,net.minecraft.world.entity.EquipmentSlot.LEGS)
                + "\" feet=\"" + worn(body,net.minecraft.world.entity.EquipmentSlot.FEET)
                + "\" offhand=\"" + worn(body,net.minecraft.world.entity.EquipmentSlot.OFFHAND) + "\"/>";
    }

    /** Plain-text equipment summary safe for XML-escaped event bodies (no raw tags). */
    public static String equipmentText(NumenPlayer body) {
        return "Equipment: head=" + worn(body, net.minecraft.world.entity.EquipmentSlot.HEAD)
                + ", chest=" + worn(body, net.minecraft.world.entity.EquipmentSlot.CHEST)
                + ", legs=" + worn(body, net.minecraft.world.entity.EquipmentSlot.LEGS)
                + ", feet=" + worn(body, net.minecraft.world.entity.EquipmentSlot.FEET)
                + ", offhand=" + worn(body, net.minecraft.world.entity.EquipmentSlot.OFFHAND) + ".";
    }

    public static void taskOwner(NumenPlayer body, TaskRecord<?> task, Task owner, Task taskSlot) {
        ModelBody state = body.state(ModelBody.class, ModelBody::new);
        String previous = state.paused;
        state.paused = task == null || owner == null || owner == taskSlot ? ""
                : "<body_task_pause id=\"" + task.publicId() + "\" by=\"" + NumenEvents.escape(owner.name()) + "\"/>";
        if (!previous.equals(state.paused) && task != null)
            com.strata.StrataMod.LOG.info("[strata-job] body={} task={} state={} tick={}",body.getUUID(),
                    task.publicId(),state.paused.isEmpty() ? "resumed" : "paused", body.level().getGameTime());
    }

    public static String describe(NumenPlayer body) {
        var abilities = Abilities.live(body);
        var task = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        var pvpTier = com.strata.tactics.PlayerCombat.tier(body.getUUID());
        return "<abilities mode=\"" + body.gameMode.getGameModeForPlayer().getName()
                + "\" fly=\"" + abilities.available("numen.move.fly") + "\" gamemaster=\"" + abilities.master()
                + "\" delegate=\"true\" direct_delegate=\"" + abilities.canDirectDelegate()
                + "\" strata_admin=\"" + abilities.admin() + "\"/>"
                + "<combat vex=\"" + com.strata.tactics.TacticalSettings.enabled()
                + "\" server_pvp=\"" + com.strata.tactics.PlayerCombat.pvp(body.level())
                + "\" pvp_tier=\"" + pvpTier.wire() + "\"/>"
                + (abilities.creative() ? "<observer watch=\"" + NumenEvents.escape(com.strata.api.ObserveApi.watching(body))
                + "\" edit=\"" + com.strata.api.CreativeApi.phase(body) + "\"/>" : "")
                + equipment(body)
                + com.strata.tactics.EndermanWatch.of(body).summary(body)
                + "<vitals hp=\"" + body.getHealth() + "\" max_hp=\"" + body.getMaxHealth()
                + "\" hunger=\"" + body.getFoodData().getFoodLevel() + "\" free_slots=\""
                + body.getInventory().getNonEquipmentItems().stream().filter(net.minecraft.world.item.ItemStack::isEmpty).count() + "\"/>"
                + "<location dimension=\"" + body.level().dimension().identifier() + "\" x=\"" + body.getBlockX()
                + "\" y=\"" + body.getBlockY() + "\" z=\"" + body.getBlockZ() + "\"/>"
                + (task == null ? "" : "<active_job id=\"" + task.publicId() + "\" action=\""
                        + NumenEvents.escape(com.strata.api.WorkLuaEntries.helpName(String.valueOf(task.getToolName()))) + "\" state=\"" + (body.state(ModelBody.class,ModelBody::new).paused.isEmpty() ? task.getState().name().toLowerCase(java.util.Locale.ROOT) : "paused") + "\"/>")
                + com.strata.pickup.PickupDecisions.of(body).summary(body)
                + body.state(ModelBody.class, ModelBody::new).paused;
    }
}
