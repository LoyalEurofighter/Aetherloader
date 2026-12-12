package net.fabricmc.fabric.api.event.lifecycle.v1;

import aether.runtime.HybridEventBus;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;

public final class ServerLifecycleEvents {

    @FunctionalInterface
    public interface ServerStarting {
        void onServerStarting(Object server);
    }

    @FunctionalInterface
    public interface ServerStarted {
        void onServerStarted(Object server);
    }

    public static final class EventChannel<T> {
        private final java.util.function.Consumer<T> registrar;

        EventChannel(java.util.function.Consumer<T> registrar) {
            this.registrar = registrar;
        }

        public void register(T listener) {
            registrar.accept(listener);
        }
    }

    private static volatile HybridEventBus activeBus;

    public static final EventChannel<ServerStarting> SERVER_STARTING = new EventChannel<>(listener -> {
        if (activeBus != null) {
            activeBus.subscribe(ServerStartingEvent.class, ev -> listener.onServerStarting(ev.getServer()));
        }
    });

    public static final EventChannel<ServerStarted> SERVER_STARTED = new EventChannel<>(listener -> {
        if (activeBus != null) {
            activeBus.subscribe(ServerStartedEvent.class, ev -> listener.onServerStarted(ev.getServer()));
        }
    });

    private ServerLifecycleEvents() {}

    public static void attachBus(HybridEventBus bus) {
        activeBus = bus;
    }
}
