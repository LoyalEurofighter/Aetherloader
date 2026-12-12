package net.minecraftforge.network;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class NetworkRegistry {

    private static final ConcurrentHashMap<ResourceLocation, SimpleChannel> CHANNELS = new ConcurrentHashMap<>();

    private NetworkRegistry() {}

    public static SimpleChannel newSimpleChannel(
            ResourceLocation name,
            Supplier<String> networkProtocolVersion,
            Predicate<String> clientAcceptedVersions,
            Predicate<String> serverAcceptedVersions) {
        String version = networkProtocolVersion.get();
        if (!clientAcceptedVersions.test(version) || !serverAcceptedVersions.test(version)) {
            throw new IllegalStateException("Incompatible protocol version '" + version + "' for channel " + name);
        }
        SimpleChannel channel = new SimpleChannel(name, version);
        CHANNELS.put(name, channel);
        return channel;
    }

    public static SimpleChannel findChannel(ResourceLocation name) {
        return CHANNELS.get(name);
    }

    public static Map<ResourceLocation, SimpleChannel> allChannels() {
        return Map.copyOf(CHANNELS);
    }
}
