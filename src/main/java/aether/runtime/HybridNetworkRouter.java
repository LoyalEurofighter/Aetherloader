package aether.runtime;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class HybridNetworkRouter {

    public enum Direction {
        CLIENT_TO_SERVER,
        SERVER_TO_CLIENT
    }

    @FunctionalInterface
    public interface PayloadHandler {
        void onPayload(ResourceLocation channel, Object endpoint, FriendlyByteBuf payload);
    }

    private static final HybridNetworkRouter INSTANCE = new HybridNetworkRouter();

    private final ConcurrentHashMap<ResourceLocation, CopyOnWriteArrayList<PayloadHandler>> serverReceivers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ResourceLocation, CopyOnWriteArrayList<PayloadHandler>> clientReceivers = new ConcurrentHashMap<>();

    private HybridNetworkRouter() {}

    public static HybridNetworkRouter get() {
        return INSTANCE;
    }

    public void registerServerReceiver(ResourceLocation channel, PayloadHandler handler) {
        serverReceivers.computeIfAbsent(channel, _ -> new CopyOnWriteArrayList<>()).add(handler);
    }

    public void unregisterServerReceiver(ResourceLocation channel) {
        serverReceivers.remove(channel);
    }

    public void registerClientReceiver(ResourceLocation channel, PayloadHandler handler) {
        clientReceivers.computeIfAbsent(channel, _ -> new CopyOnWriteArrayList<>()).add(handler);
    }

    public void unregisterClientReceiver(ResourceLocation channel) {
        clientReceivers.remove(channel);
    }

    public void sendToServer(ResourceLocation channel, Object player, byte[] rawPayload) {
        dispatch(Direction.CLIENT_TO_SERVER, channel, player, rawPayload);
    }

    public void sendToClient(ResourceLocation channel, Object player, byte[] rawPayload) {
        dispatch(Direction.SERVER_TO_CLIENT, channel, player, rawPayload);
    }

    public void dispatch(Direction direction, ResourceLocation channel, Object endpoint, byte[] rawPayload) {
        ConcurrentHashMap<ResourceLocation, CopyOnWriteArrayList<PayloadHandler>> table =
                direction == Direction.CLIENT_TO_SERVER ? serverReceivers : clientReceivers;
        CopyOnWriteArrayList<PayloadHandler> handlers = table.get(channel);
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        for (PayloadHandler handler : handlers) {
            handler.onPayload(channel, endpoint, new FriendlyByteBuf(rawPayload));
        }
    }

    public boolean hasServerReceiver(ResourceLocation channel) {
        CopyOnWriteArrayList<PayloadHandler> list = serverReceivers.get(channel);
        return list != null && !list.isEmpty();
    }

    public boolean hasClientReceiver(ResourceLocation channel) {
        CopyOnWriteArrayList<PayloadHandler> list = clientReceivers.get(channel);
        return list != null && !list.isEmpty();
    }
}
