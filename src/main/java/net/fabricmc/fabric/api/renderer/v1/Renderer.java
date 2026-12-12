package net.fabricmc.fabric.api.renderer.v1;

public interface Renderer {

    String id();

    default Object meshBuilder() {
        return new Object();
    }
}
