package net.fabricmc.fabric.api.blockrenderlayer.v1;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public interface BlockRenderLayerMap {

    BlockRenderLayerMap INSTANCE = new Impl();

    void putBlock(Object block, String renderLayer);

    void putBlocks(String renderLayer, Object... blocks);

    String getRenderLayer(Object block);

    Map<Object, String> entries();

    final class Impl implements BlockRenderLayerMap {
        private final ConcurrentHashMap<Object, String> blockLayers = new ConcurrentHashMap<>();

        private Impl() {}

        @Override
        public void putBlock(Object block, String renderLayer) {
            if (block == null || renderLayer == null || renderLayer.isBlank()) {
                throw new IllegalArgumentException("Block and renderLayer must not be null/blank");
            }
            blockLayers.put(block, renderLayer);
        }

        @Override
        public void putBlocks(String renderLayer, Object... blocks) {
            for (Object block : blocks) {
                putBlock(block, renderLayer);
            }
        }

        @Override
        public String getRenderLayer(Object block) {
            return block == null ? null : blockLayers.get(block);
        }

        @Override
        public Map<Object, String> entries() {
            return Map.copyOf(blockLayers);
        }
    }
}
