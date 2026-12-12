package net.fabricmc.fabric.api.client.rendering.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

public final class WorldRenderEvents {

    public record WorldRenderContext(Object world, float tickDelta, Object camera) {}

    @FunctionalInterface
    public interface Start {
        void onStart(WorldRenderContext context);
    }

    @FunctionalInterface
    public interface AfterEntities {
        void afterEntities(WorldRenderContext context);
    }

    @FunctionalInterface
    public interface End {
        void onEnd(WorldRenderContext context);
    }

    public static final Event<Start> START = EventFactory.createArrayBacked(
            Start.class,
            listeners -> context -> {
                for (Start listener : listeners) {
                    listener.onStart(context);
                }
            });

    public static final Event<AfterEntities> AFTER_ENTITIES = EventFactory.createArrayBacked(
            AfterEntities.class,
            listeners -> context -> {
                for (AfterEntities listener : listeners) {
                    listener.afterEntities(context);
                }
            });

    public static final Event<End> END = EventFactory.createArrayBacked(
            End.class,
            listeners -> context -> {
                for (End listener : listeners) {
                    listener.onEnd(context);
                }
            });

    private WorldRenderEvents() {}
}
