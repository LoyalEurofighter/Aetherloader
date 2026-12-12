package aether.runtime;

import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ClientRenderBridge {

    public static final Set<String> VALID_RENDER_TYPES = Set.of("solid", "cutout", "cutout_mipped", "translucent");

    public record BakedModelAdapter(
            ResourceLocation modelId,
            Object vanillaBakedModel,
            boolean fabricBakedModel,
            boolean useAmbientOcclusion,
            boolean isGui3d) {}

    @FunctionalInterface
    public interface ChunkRebuildListener {
        void onChunkRebuild(int chunkX, int chunkY, int chunkZ, List<ResourceLocation> activeModels);
    }

    private static final ClientRenderBridge INSTANCE = new ClientRenderBridge();

    private final ConcurrentHashMap<ResourceLocation, BakedModelAdapter> models = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Object, String> forgeRenderTypes = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ChunkRebuildListener> chunkRebuildListeners = new CopyOnWriteArrayList<>();

    private ClientRenderBridge() {}

    public static ClientRenderBridge get() {
        return INSTANCE;
    }

    public void registerModel(ResourceLocation modelId, BakedModelAdapter adapter) {
        if (modelId == null || adapter == null) {
            throw new IllegalArgumentException("Model ID and adapter must not be null");
        }
        models.put(modelId, adapter);
    }

    public BakedModelAdapter getModel(ResourceLocation modelId) {
        return modelId == null ? null : models.get(modelId);
    }

    public Map<ResourceLocation, BakedModelAdapter> registeredModels() {
        return Map.copyOf(models);
    }

    public void setRenderType(Object block, String renderType) {
        if (block == null || renderType == null || !VALID_RENDER_TYPES.contains(renderType)) {
            throw new IllegalArgumentException("Invalid render type: " + renderType);
        }
        forgeRenderTypes.put(block, renderType);
    }

    public String getRenderType(Object block) {
        if (block == null) {
            return "solid";
        }
        String fabricLayer = BlockRenderLayerMap.INSTANCE.getRenderLayer(block);
        if (fabricLayer != null) {
            return fabricLayer;
        }
        return forgeRenderTypes.getOrDefault(block, "solid");
    }

    public void registerChunkRebuildListener(ChunkRebuildListener listener) {
        chunkRebuildListeners.add(listener);
    }

    public void onChunkRebuild(int chunkX, int chunkY, int chunkZ, Runnable vanillaRebuild) {
        if (vanillaRebuild != null) {
            vanillaRebuild.run();
        }
        List<ResourceLocation> active = List.copyOf(models.keySet());
        for (ChunkRebuildListener listener : chunkRebuildListeners) {
            listener.onChunkRebuild(chunkX, chunkY, chunkZ, active);
        }
    }

    public Renderer activeFabricRenderer() {
        return RendererAccess.INSTANCE.getRenderer();
    }
}
