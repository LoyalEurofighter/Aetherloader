package net.fabricmc.fabric.api.resource;

import net.minecraft.resources.ResourceLocation;

public interface SimpleSynchronousResourceReloadListener {

    ResourceLocation getFabricId();

    void onResourceManagerReload(Object resourceManager);
}
