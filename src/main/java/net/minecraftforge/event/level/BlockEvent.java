package net.minecraftforge.event.level;

import net.minecraftforge.eventbus.api.Event;

public class BlockEvent extends Event {

    private final Object level;
    private final Object pos;
    private final Object state;

    public BlockEvent(Object level, Object pos, Object state) {
        this.level = level;
        this.pos = pos;
        this.state = state;
    }

    public Object getLevel() {
        return level;
    }

    public Object getPos() {
        return pos;
    }

    public Object getState() {
        return state;
    }

    public static class BreakEvent extends BlockEvent {
        private final Object player;
        private int expToDrop;

        public BreakEvent(Object level, Object pos, Object state, Object player) {
            super(level, pos, state);
            this.player = player;
        }

        public Object getPlayer() {
            return player;
        }

        public int getExpToDrop() {
            return expToDrop;
        }

        public void setExpToDrop(int expToDrop) {
            this.expToDrop = expToDrop;
        }
    }

    public static class EntityPlaceEvent extends BlockEvent {
        private final Object entity;
        private final Object placedAgainst;

        public EntityPlaceEvent(Object level, Object pos, Object state, Object entity, Object placedAgainst) {
            super(level, pos, state);
            this.entity = entity;
            this.placedAgainst = placedAgainst;
        }

        public Object getEntity() {
            return entity;
        }

        public Object getPlacedAgainst() {
            return placedAgainst;
        }
    }
}
