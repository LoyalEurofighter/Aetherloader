package net.minecraftforge.event.server;

import net.minecraftforge.eventbus.api.Event;

public final class ServerStartedEvent extends Event {
    private final Object server;

    public ServerStartedEvent(Object server) {
        this.server = server;
    }

    public Object getServer() {
        return server;
    }
}
