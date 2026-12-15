package net.alpaka.addons.mixin;

import net.alpaka.addons.features.hitmarker.HitMarkerFeature;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The hurt animations and deaths the server reports, for {@link HitMarkerFeature}. Only read: the
 * calls go on as before.
 */
@Mixin(LivingEntity.class)
public class LivingEntityHitMarkerMixin {

    /** The damage event: the server telling that this entity took damage. */
    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void alpaka$hitMarkerHurt(DamageSource source, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level().isClientSide()) HitMarkerFeature.onHurt(self);
    }

    /** The hurt animation packet, which tells the same for some entities. */
    @Inject(method = "animateHurt", at = @At("HEAD"))
    private void alpaka$hitMarkerHurtAnimation(float yaw, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level().isClientSide()) HitMarkerFeature.onHurt(self);
    }

    @Inject(method = "handleEntityEvent", at = @At("HEAD"))
    private void alpaka$hitMarkerDeath(byte id, CallbackInfo ci) {
        if (id != EntityEvent.DEATH) return;
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level().isClientSide()) HitMarkerFeature.onDeath(self);
    }
}
