package net.minecraftforge.network.simple;

import aether.runtime.HybridNetworkRouter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class SimpleChannel {

    private record CodecEntry<MSG>(
            int id,
            Class<MSG> type,
            BiConsumer<MSG, FriendlyByteBuf> encoder,
            Function<FriendlyByteBuf, MSG> decoder,
            BiConsumer<MSG, Supplier<NetworkEvent.Context>> handler) {}

    private final ResourceLocation channelId;
    private final String protocolVersion;
    private final ConcurrentHashMap<Integer, CodecEntry<?>> byId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Class<?>, CodecEntry<?>> byClass = new ConcurrentHashMap<>();

    public SimpleChannel(ResourceLocation channelId, String protocolVersion) {
        this.channelId = channelId;
        this.protocolVersion = protocolVersion;
        HybridNetworkRouter router = HybridNetworkRouter.get();
        router.registerServerReceiver(channelId, (_, endpoint, buf) ->
                handleIncoming(buf, NetworkDirection.PLAY_TO_SERVER, endpoint));
        router.registerClientReceiver(channelId, (_, endpoint, buf) ->
                handleIncoming(buf, NetworkDirection.PLAY_TO_CLIENT, endpoint));
    }

    public ResourceLocation channelId() {
        return channelId;
    }

    public String protocolVersion() {
        return protocolVersion;
    }

    public <MSG> void registerMessage(
            int id,
            Class<MSG> messageType,
            BiConsumer<MSG, FriendlyByteBuf> encoder,
            Function<FriendlyByteBuf, MSG> decoder,
            BiConsumer<MSG, Supplier<NetworkEvent.Context>> messageConsumer) {
        CodecEntry<MSG> entry = new CodecEntry<>(id, messageType, encoder, decoder, messageConsumer);
        byId.put(id, entry);
        byClass.put(messageType, entry);
    }

    public <MSG> void sendToServer(MSG message) {
        sendToServer(message, "LocalClient");
    }

    public <MSG> void sendToServer(MSG message, Object sender) {
        byte[] bytes = encodePacket(message);
        HybridNetworkRouter.get().sendToServer(channelId, sender, bytes);
    }

    public <MSG> void sendToClient(MSG message, Object targetPlayer) {
        byte[] bytes = encodePacket(message);
        HybridNetworkRouter.get().sendToClient(channelId, targetPlayer, bytes);
    }

    public <MSG> void sendToClient(MSG message) {
        sendToClient(message, null);
    }

    @SuppressWarnings("unchecked")
    private <MSG> byte[] encodePacket(MSG message) {
        CodecEntry<MSG> codec = (CodecEntry<MSG>) byClass.get(message.getClass());
        if (codec == null) {
            throw new IllegalArgumentException("Unregistered packet class on " + channelId + ": " + message.getClass().getName());
        }
        FriendlyByteBuf buf = new FriendlyByteBuf();
        buf.writeVarInt(codec.id());
        codec.encoder().accept(message, buf);
        return buf.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private <MSG> void handleIncoming(FriendlyByteBuf buf, NetworkDirection direction, Object endpoint) {
        int packetId = buf.readVarInt();
        CodecEntry<MSG> codec = (CodecEntry<MSG>) byId.get(packetId);
        if (codec == null) {
            return;
        }
        MSG decoded = codec.decoder().apply(buf);
        NetworkEvent.Context ctx = new NetworkEvent.Context(direction, endpoint);
        codec.handler().accept(decoded, () -> ctx);
    }
}
