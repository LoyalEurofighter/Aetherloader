package net.fabricmc.fabric.api.networking.v1;

import aether.runtime.HybridNetworkRouter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

public final class ClientPlayNetworking {

    @FunctionalInterface
    public interface PlayChannelHandler {
        void receive(Object client, Object handler, FriendlyByteBuf buf, PacketSender responseSender);
    }

    private static volatile Object activeClient = "MinecraftClient";

    private ClientPlayNetworking() {}

    public static void attachClient(Object client) {
        activeClient = client;
    }

    public static boolean registerGlobalReceiver(ResourceLocation channelName, PlayChannelHandler channelHandler) {
        HybridNetworkRouter.get().registerClientReceiver(channelName, (_, _, buf) -> {
            PacketSender responder = ClientPlayNetworking::send;
            channelHandler.receive(activeClient, "ClientPacketListener", buf, responder);
        });
        return true;
    }

    public static void unregisterGlobalReceiver(ResourceLocation channelName) {
        HybridNetworkRouter.get().unregisterClientReceiver(channelName);
    }

    public static void send(ResourceLocation channelName, FriendlyByteBuf buf) {
        HybridNetworkRouter.get().sendToServer(channelName, "LocalClient", buf.toByteArray());
    }
}
