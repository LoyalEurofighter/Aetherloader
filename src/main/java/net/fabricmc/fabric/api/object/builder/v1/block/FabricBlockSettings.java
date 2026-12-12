package net.fabricmc.fabric.api.object.builder.v1.block;

public final class FabricBlockSettings {

    private float hardness;
    private float resistance;
    private int luminance;
    private boolean requiresTool;
    private boolean opaque = true;

    private FabricBlockSettings() {}

    public static FabricBlockSettings create() {
        return new FabricBlockSettings();
    }

    public FabricBlockSettings strength(float strength) {
        this.hardness = strength;
        this.resistance = strength;
        return this;
    }

    public FabricBlockSettings strength(float hardness, float resistance) {
        this.hardness = hardness;
        this.resistance = resistance;
        return this;
    }

    public FabricBlockSettings luminance(int luminance) {
        this.luminance = luminance;
        return this;
    }

    public FabricBlockSettings requiresTool() {
        this.requiresTool = true;
        return this;
    }

    public FabricBlockSettings nonOpaque() {
        this.opaque = false;
        return this;
    }

    public float hardness() {
        return hardness;
    }

    public float resistance() {
        return resistance;
    }

    public int luminance() {
        return luminance;
    }

    public boolean isRequiresTool() {
        return requiresTool;
    }

    public boolean isOpaque() {
        return opaque;
    }
}
