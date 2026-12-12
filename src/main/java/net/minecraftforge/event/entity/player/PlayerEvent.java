package net.minecraftforge.event.entity.player;

import net.minecraftforge.eventbus.api.Event;

public class PlayerEvent extends Event {

    private final Object player;

    public PlayerEvent(Object player) {
        this.player = player;
    }

    public Object getEntity() {
        return player;
    }

    public Object getPlayer() {
        return player;
    }

    public static class PlayerLoggedInEvent extends PlayerEvent {
        public PlayerLoggedInEvent(Object player) {
            super(player);
        }
    }

    public static class PlayerLoggedOutEvent extends PlayerEvent {
        public PlayerLoggedOutEvent(Object player) {
            super(player);
        }
    }

    public static class BreakSpeed extends PlayerEvent {
        private final Object state;
        private final float originalSpeed;
        private final Object pos;
        private float newSpeed;

        public BreakSpeed(Object player, Object state, float originalSpeed, Object pos) {
            super(player);
            this.state = state;
            this.originalSpeed = originalSpeed;
            this.newSpeed = originalSpeed;
            this.pos = pos;
        }

        public Object getState() {
            return state;
        }

        public float getOriginalSpeed() {
            return originalSpeed;
        }

        public float getNewSpeed() {
            return newSpeed;
        }

        public void setNewSpeed(float newSpeed) {
            this.newSpeed = newSpeed;
        }

        public Object getPosition() {
            return pos;
        }
    }
}
