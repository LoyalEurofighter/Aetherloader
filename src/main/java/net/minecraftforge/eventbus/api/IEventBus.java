package net.minecraftforge.eventbus.api;

import aether.runtime.HybridEventBus;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

public interface IEventBus {
    <T extends Event> void addListener(Class<T> eventType, Consumer<T> consumer);
    void register(Object target);
    boolean post(Event event);

    static IEventBus wrap(HybridEventBus hybridBus) {
        return new IEventBus() {
            @Override
            public <T extends Event> void addListener(Class<T> eventType, Consumer<T> consumer) {
                hybridBus.subscribe(eventType, consumer);
            }

            @Override
            @SuppressWarnings("unchecked")
            public void register(Object target) {
                Class<?> clazz = target instanceof Class<?> c ? c : target.getClass();
                Object instance = target instanceof Class<?> ? null : target;
                for (Method m : clazz.getDeclaredMethods()) {
                    if (!m.isAnnotationPresent(SubscribeEvent.class)) {
                        continue;
                    }
                    if (instance == null && !Modifier.isStatic(m.getModifiers())) {
                        continue;
                    }
                    if (m.getParameterCount() != 1 || !Event.class.isAssignableFrom(m.getParameterTypes()[0])) {
                        continue;
                    }
                    m.setAccessible(true);
                    Class<Event> eventType = (Class<Event>) m.getParameterTypes()[0];
                    hybridBus.subscribe(eventType, ev -> {
                        try {
                            m.invoke(instance, ev);
                        } catch (Exception e) {
                            throw new RuntimeException("Failed to invoke @SubscribeEvent " + m.getName(), e);
                        }
                    });
                }
            }

            @Override
            public boolean post(Event event) {
                hybridBus.post(event);
                return event.isCanceled();
            }
        };
    }
}
