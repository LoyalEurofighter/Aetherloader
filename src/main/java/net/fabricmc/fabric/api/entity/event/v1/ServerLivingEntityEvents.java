package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

public final class ServerLivingEntityEvents {

    @FunctionalInterface
    public interface AllowDamage {
        boolean allowDamage(Object entity, Object source, float amount);
    }

    @FunctionalInterface
    public interface AfterDeath {
        void afterDeath(Object entity, Object damageSource);
    }

    public static final Event<AllowDamage> ALLOW_DAMAGE = EventFactory.createArrayBacked(
            AllowDamage.class,
            listeners -> (entity, source, amount) -> {
                for (AllowDamage listener : listeners) {
                    if (!listener.allowDamage(entity, source, amount)) {
                        return false;
                    }
                }
                return true;
            });

    public static final Event<AfterDeath> AFTER_DEATH = EventFactory.createArrayBacked(
            AfterDeath.class,
            listeners -> (entity, damageSource) -> {
                for (AfterDeath listener : listeners) {
                    listener.afterDeath(entity, damageSource);
                }
            });

    private ServerLivingEntityEvents() {}
}
