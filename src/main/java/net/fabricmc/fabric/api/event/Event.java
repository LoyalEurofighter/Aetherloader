package net.fabricmc.fabric.api.event;

import java.lang.reflect.Array;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

public abstract class Event<T> {

    public abstract T invoker();

    public abstract void register(T listener);

    static <T> Event<T> create(Class<? super T> type, Function<T[], T> invokerFactory) {
        return new ArrayBackedEvent<>(type, invokerFactory);
    }

    private static final class ArrayBackedEvent<T> extends Event<T> {
        private final Class<? super T> type;
        private final Function<T[], T> invokerFactory;
        private final CopyOnWriteArrayList<T> handlers = new CopyOnWriteArrayList<>();
        private volatile T cachedInvoker;

        @SuppressWarnings("unchecked")
        ArrayBackedEvent(Class<? super T> type, Function<T[], T> invokerFactory) {
            this.type = type;
            this.invokerFactory = invokerFactory;
            this.cachedInvoker = invokerFactory.apply((T[]) Array.newInstance(type, 0));
        }

        @Override
        public T invoker() {
            return cachedInvoker;
        }

        @Override
        @SuppressWarnings("unchecked")
        public synchronized void register(T listener) {
            handlers.add(listener);
            List<T> snapshot = List.copyOf(handlers);
            T[] array = snapshot.toArray((T[]) Array.newInstance(type, snapshot.size()));
            cachedInvoker = invokerFactory.apply(array);
        }
    }
}
