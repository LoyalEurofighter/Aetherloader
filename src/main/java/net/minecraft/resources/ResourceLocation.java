package net.minecraft.resources;

import java.util.Objects;

public final class ResourceLocation implements Comparable<ResourceLocation> {

    private final String namespace;
    private final String path;

    public ResourceLocation(String namespace, String path) {
        if (namespace == null || namespace.isEmpty() || path == null || path.isEmpty()) {
            throw new IllegalArgumentException("Invalid ResourceLocation: " + namespace + ":" + path);
        }
        this.namespace = namespace;
        this.path = path;
    }

    public static ResourceLocation of(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation fromNamespaceAndPath(String namespace, String path) {
        return new ResourceLocation(namespace, path);
    }

    public static ResourceLocation parse(String location) {
        ResourceLocation parsed = tryParse(location);
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid ResourceLocation: " + location);
        }
        return parsed;
    }

    public static ResourceLocation tryParse(String location) {
        if (location == null || location.isEmpty()) {
            return null;
        }
        int colon = location.indexOf(':');
        if (colon < 0) {
            return new ResourceLocation("minecraft", location);
        }
        if (colon == 0 || colon == location.length() - 1 || location.indexOf(':', colon + 1) >= 0) {
            return null;
        }
        return new ResourceLocation(location.substring(0, colon), location.substring(colon + 1));
    }

    public String getNamespace() {
        return namespace;
    }

    public String getPath() {
        return path;
    }

    @Override
    public int compareTo(ResourceLocation other) {
        int cmp = namespace.compareTo(other.namespace);
        return cmp != 0 ? cmp : path.compareTo(other.path);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof ResourceLocation other
                && namespace.equals(other.namespace)
                && path.equals(other.path);
    }

    @Override
    public int hashCode() {
        return Objects.hash(namespace, path);
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }
}
