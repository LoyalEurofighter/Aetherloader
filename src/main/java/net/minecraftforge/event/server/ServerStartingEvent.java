package net.minecraftforge.event.server;

import net.minecraftforge.eventbus.api.Event;

public final class ServerStartingEvent extends Event {
    private final Object server;

    public ServerStartingEvent(Object server) {
        this.server = server;
    }

    public Object getServer() {
        return server;
    }
}
