package net.minecraftforge.event.level;

import net.minecraftforge.eventbus.api.Event;

public class LevelEvent extends Event {

    private final Object level;

    public LevelEvent(Object level) {
        this.level = level;
    }

    public Object getLevel() {
        return level;
    }

    public static class Load extends LevelEvent {
        public Load(Object level) {
            super(level);
        }
    }

    public static class Unload extends LevelEvent {
        public Unload(Object level) {
            super(level);
        }
    }

    public static class Save extends LevelEvent {
        public Save(Object level) {
            super(level);
        }
    }
}
