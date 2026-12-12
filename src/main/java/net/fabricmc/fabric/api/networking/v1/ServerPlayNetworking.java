package net.fabricmc.fabric.api.networking.v1;

import aether.runtime.HybridNetworkRouter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

public final class ServerPlayNetworking {

    @FunctionalInterface
    public interface PlayChannelHandler {
        void receive(Object server, Object player, Object handler, FriendlyByteBuf buf, PacketSender responseSender);
    }

    private static volatile Object activeServer = "MinecraftServer";

    private ServerPlayNetworking() {}

    public static void attachServer(Object server) {
        activeServer = server;
    }

    public static boolean registerGlobalReceiver(ResourceLocation channelName, PlayChannelHandler channelHandler) {
        HybridNetworkRouter.get().registerServerReceiver(channelName, (_, player, buf) -> {
            PacketSender responder = (replyChannel, replyBuf) -> send(player, replyChannel, replyBuf);
            channelHandler.receive(activeServer, player, "ServerPlayNetworkHandler", buf, responder);
        });
        return true;
    }

    public static void unregisterGlobalReceiver(ResourceLocation channelName) {
        HybridNetworkRouter.get().unregisterServerReceiver(channelName);
    }

    public static void send(Object player, ResourceLocation channelName, FriendlyByteBuf buf) {
        HybridNetworkRouter.get().sendToClient(channelName, player, buf.toByteArray());
    }
}
