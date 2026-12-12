package net.minecraftforge.event.entity;

import net.minecraftforge.eventbus.api.Event;

public class EntityJoinLevelEvent extends Event {

    private final Object entity;
    private final Object level;
    private final boolean loadedFromDisk;

    public EntityJoinLevelEvent(Object entity, Object level) {
        this(entity, level, false);
    }

    public EntityJoinLevelEvent(Object entity, Object level, boolean loadedFromDisk) {
        this.entity = entity;
        this.level = level;
        this.loadedFromDisk = loadedFromDisk;
    }

    public Object getEntity() {
        return entity;
    }

    public Object getLevel() {
        return level;
    }

    public boolean loadedFromDisk() {
        return loadedFromDisk;
    }
}
