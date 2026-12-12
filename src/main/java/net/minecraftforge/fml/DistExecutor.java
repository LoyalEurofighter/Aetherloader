package net.minecraftforge.fml;

import net.minecraftforge.api.distmarker.Dist;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

public final class DistExecutor {

    private static volatile Dist currentDist = Dist.CLIENT;

    private DistExecutor() {}

    public static void setCurrentDist(Dist dist) {
        currentDist = dist;
    }

    public static Dist getCurrentDist() {
        return currentDist;
    }

    public static void unsafeRunWhenOn(Dist dist, Supplier<Runnable> toRun) {
        if (currentDist == dist) {
            toRun.get().run();
        }
    }

    public static <T> T unsafeCallWhenOn(Dist dist, Supplier<Callable<T>> toRun) {
        if (currentDist == dist) {
            try {
                return toRun.get().call();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        return null;
    }

    public static <T> T unsafeRunForDist(Supplier<Supplier<T>> clientTarget, Supplier<Supplier<T>> serverTarget) {
        return currentDist == Dist.CLIENT ? clientTarget.get().get() : serverTarget.get().get();
    }
}
