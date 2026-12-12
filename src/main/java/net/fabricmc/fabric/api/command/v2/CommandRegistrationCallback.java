package net.fabricmc.fabric.api.command.v2;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

@FunctionalInterface
public interface CommandRegistrationCallback {

    Event<CommandRegistrationCallback> EVENT = EventFactory.createArrayBacked(
            CommandRegistrationCallback.class,
            listeners -> (dispatcher, registryAccess, environment) -> {
                for (CommandRegistrationCallback listener : listeners) {
                    listener.register(dispatcher, registryAccess, environment);
                }
            });

    void register(Object dispatcher, Object registryAccess, Object environment);
}
