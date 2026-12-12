package net.fabricmc.fabric.api.resource;

import aether.runtime.PackRepositoryBridge;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ResourceManagerHelper {

    public enum ResourceType {
        CLIENT_RESOURCES,
        SERVER_DATA
    }

    private static final EnumMap<ResourceType, ResourceManagerHelper> INSTANCES = new EnumMap<>(ResourceType.class);

    static {
        for (ResourceType type : ResourceType.values()) {
            INSTANCES.put(type, new ResourceManagerHelper(type));
        }
    }

    private final ResourceType resourceType;
    private final CopyOnWriteArrayList<SimpleSynchronousResourceReloadListener> listeners = new CopyOnWriteArrayList<>();

    private ResourceManagerHelper(ResourceType resourceType) {
        this.resourceType = resourceType;
    }

    public static ResourceManagerHelper get(ResourceType type) {
        return INSTANCES.get(type);
    }

    public ResourceType getType() {
        return resourceType;
    }

    public void registerReloadListener(SimpleSynchronousResourceReloadListener listener) {
        listeners.add(listener);
    }

    public List<SimpleSynchronousResourceReloadListener> getListeners() {
        return Collections.unmodifiableList(listeners);
    }

    public void reloadAll(Object resourceManager) {
        Object manager = resourceManager != null ? resourceManager : PackRepositoryBridge.get();
        for (SimpleSynchronousResourceReloadListener listener : listeners) {
            listener.onResourceManagerReload(manager);
        }
    }
}
