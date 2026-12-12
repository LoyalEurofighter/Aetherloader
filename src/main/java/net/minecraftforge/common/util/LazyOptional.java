package net.minecraftforge.common.util;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class LazyOptional<T> {

    private static final LazyOptional<?> EMPTY = new LazyOptional<>(null);

    private final Supplier<T> supplier;
    private final CopyOnWriteArrayList<Consumer<LazyOptional<T>>> listeners = new CopyOnWriteArrayList<>();
    private final Object lock = new Object();
    private volatile T resolved;
    private volatile boolean valid = true;

    private LazyOptional(Supplier<T> supplier) {
        this.supplier = supplier;
        if (supplier == null) {
            this.valid = false;
        }
    }

    public static <T> LazyOptional<T> of(Supplier<T> supplier) {
        Objects.requireNonNull(supplier, "supplier");
        return new LazyOptional<>(supplier);
    }

    @SuppressWarnings("unchecked")
    public static <T> LazyOptional<T> empty() {
        return (LazyOptional<T>) EMPTY;
    }

    private T getValue() {
        if (!valid || supplier == null) {
            return null;
        }
        T current = resolved;
        if (current == null) {
            synchronized (lock) {
                if (resolved == null && valid) {
                    resolved = supplier.get();
                }
                current = resolved;
            }
        }
        return current;
    }

    public boolean isPresent() {
        return valid && getValue() != null;
    }

    public void ifPresent(Consumer<? super T> consumer) {
        T val = getValue();
        if (valid && val != null) {
            consumer.accept(val);
        }
    }

    public T orElse(T other) {
        T val = getValue();
        return (valid && val != null) ? val : other;
    }

    public <X extends Throwable> T orElseThrow(Supplier<? extends X> exceptionSupplier) throws X {
        T val = getValue();
        if (!valid || val == null) {
            throw exceptionSupplier.get();
        }
        return val;
    }

    public Optional<T> resolve() {
        return Optional.ofNullable(valid ? getValue() : null);
    }

    @SuppressWarnings("unchecked")
    public <X> LazyOptional<X> cast() {
        return (LazyOptional<X>) this;
    }

    public void addListener(Consumer<LazyOptional<T>> listener) {
        if (!valid) {
            listener.accept(this);
        } else {
            listeners.add(listener);
        }
    }

    public void invalidate() {
        if (!valid || supplier == null) {
            return;
        }
        valid = false;
        for (Consumer<LazyOptional<T>> listener : listeners) {
            listener.accept(this);
        }
    }
}
