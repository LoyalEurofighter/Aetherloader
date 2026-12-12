package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.network.FriendlyByteBuf;

public final class PacketByteBufs {

    private PacketByteBufs() {}

    public static FriendlyByteBuf create() {
        return new FriendlyByteBuf();
    }

    public static FriendlyByteBuf empty() {
        return new FriendlyByteBuf(0);
    }

    public static FriendlyByteBuf copy(FriendlyByteBuf buf) {
        return buf.copy();
    }
}
