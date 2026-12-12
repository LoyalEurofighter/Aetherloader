package net.fabricmc.fabric.api.renderer.v1;

public interface RendererAccess {

    RendererAccess INSTANCE = new Impl();

    void registerRenderer(Renderer renderer);

    Renderer getRenderer();

    boolean hasRenderer();

    final class Impl implements RendererAccess {
        private volatile Renderer activeRenderer;

        private Impl() {}

        @Override
        public void registerRenderer(Renderer renderer) {
            if (renderer == null) {
                throw new IllegalArgumentException("Renderer must not be null");
            }
            if (this.activeRenderer != null && this.activeRenderer != renderer) {
                throw new IllegalStateException("A Renderer is already registered: " + this.activeRenderer.id());
            }
            this.activeRenderer = renderer;
        }

        @Override
        public Renderer getRenderer() {
            return activeRenderer;
        }

        @Override
        public boolean hasRenderer() {
            return activeRenderer != null;
        }
    }
}
