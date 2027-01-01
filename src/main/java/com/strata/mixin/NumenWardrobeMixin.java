package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.gear.Wardrobe;
import com.strata.navigation.RouteAdvice;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=Wardrobe.class,remap=false)
abstract class NumenWardrobeMixin {
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="wear", at=@At(value="INVOKE", remap=true,
            target="Lcom/dwinovo/numen/api/entity/Stacks;pick(Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/Item;)Ljava/util/Optional;"))
    private static java.util.Optional<com.dwinovo.numen.api.entity.Stacks.Pick> strata$wearable(
            java.util.Optional<com.dwinovo.numen.api.entity.Stacks.Pick> pick, NumenPlayer body, Item item, String slot) {
        return com.strata.survival.GearDurability.equipPick(body, pick);
    }

    @Inject(method="wear",at=@At("HEAD"),cancellable=true)
    private static void strata$alreadyWorn(NumenPlayer body, Item item, String requested, CallbackInfoReturnable<Wardrobe.Outcome> ci) {
        if (item==null || body.getInventory().getNonEquipmentItems().stream().anyMatch(s -> s.is(item))) return;
        for (var slot:net.minecraft.world.entity.EquipmentSlot.values()) {
            if (!slot.isArmor() || !body.getItemBySlot(slot).is(item)
                    || requested!=null && !requested.equals(slot.getName())) continue;
            RouteAdvice.of(body).wear(body,item);
            String id=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
            var change=new Wardrobe.Change(java.util.Optional.of(id),java.util.Optional.of(slot.getName()),
                    java.util.List.of(),java.util.List.of());
            ci.setReturnValue(new Wardrobe.Outcome(true,"Already wearing "+id,null,change));
            return;
        }
    }

    @Inject(method="wear",at=@At("RETURN"))
    private static void strata$manual(NumenPlayer body, Item item, String slot, CallbackInfoReturnable<Wardrobe.Outcome> ci) {
        if (ci.getReturnValue().ok()) RouteAdvice.of(body).wear(body,item);
    }
}
