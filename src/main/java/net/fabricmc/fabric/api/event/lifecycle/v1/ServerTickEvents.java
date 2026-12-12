package net.fabricmc.fabric.api.event.lifecycle.v1;

import aether.runtime.HybridEventBus;
import net.minecraftforge.event.TickEvent;

public final class ServerTickEvents {

    @FunctionalInterface
    public interface StartTick {
        void onStartTick();
    }

    @FunctionalInterface
    public interface EndTick {
        void onEndTick();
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

    public static final EventChannel<StartTick> START_SERVER_TICK = new EventChannel<>(listener -> {
        if (activeBus != null) {
            activeBus.subscribe(TickEvent.ServerTickEvent.class, ev -> {
                if (ev.phase() == TickEvent.Phase.START) {
                    listener.onStartTick();
                }
            });
        }
    });

    public static final EventChannel<EndTick> END_SERVER_TICK = new EventChannel<>(listener -> {
        if (activeBus != null) {
            activeBus.subscribe(TickEvent.ServerTickEvent.class, ev -> {
                if (ev.phase() == TickEvent.Phase.END) {
                    listener.onEndTick();
                }
            });
        }
    });

    private ServerTickEvents() {}

    public static void attachBus(HybridEventBus bus) {
        activeBus = bus;
    }
}
