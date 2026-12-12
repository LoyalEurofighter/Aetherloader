package net.minecraftforge.event.entity.living;

import net.minecraftforge.eventbus.api.Event;

public class LivingEvent extends Event {

    private final Object entity;

    public LivingEvent(Object entity) {
        this.entity = entity;
    }

    public Object getEntity() {
        return entity;
    }

    public static class LivingTickEvent extends LivingEvent {
        public LivingTickEvent(Object entity) {
            super(entity);
        }
    }

    public static class LivingHurtEvent extends LivingEvent {
        private final Object source;
        private float amount;

        public LivingHurtEvent(Object entity, Object source, float amount) {
            super(entity);
            this.source = source;
            this.amount = amount;
        }

        public Object getSource() {
            return source;
        }

        public float getAmount() {
            return amount;
        }

        public void setAmount(float amount) {
            this.amount = amount;
        }
    }
}
