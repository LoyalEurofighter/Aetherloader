package net.minecraftforge.event;

import net.minecraftforge.eventbus.api.Event;

public class TickEvent extends Event {
    public enum Phase { START, END }

    private final Phase phase;

    public TickEvent(Phase phase) {
        this.phase = phase;
    }

    public Phase phase() {
        return phase;
    }

    public static final class ServerTickEvent extends TickEvent {
        public ServerTickEvent(Phase phase) {
            super(phase);
        }
    }
}
