package net.minecraftforge.registries;

import java.util.function.Supplier;

public final class RegistryObject<T> implements Supplier<T> {
    private final String id;
    private volatile T value;

    public RegistryObject(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    void bind(T value) {
        this.value = value;
    }

    @Override
    public T get() {
        if (value == null) {
            throw new IllegalStateException("RegistryObject not yet bound: " + id);
        }
        return value;
    }

    public boolean isPresent() {
        return value != null;
    }
}
