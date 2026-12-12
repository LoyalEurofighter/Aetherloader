package net.minecraftforge.common.capabilities;

import net.minecraftforge.common.util.LazyOptional;

public interface ICapabilityProvider {

    <T> LazyOptional<T> getCapability(Capability<T> cap, Object side);

    default <T> LazyOptional<T> getCapability(Capability<T> cap) {
        return getCapability(cap, null);
    }
}
