package net.minecraftforge.fml.event.lifecycle;

import net.minecraftforge.eventbus.api.Event;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class FMLClientSetupEvent extends Event {
    private final List<Runnable> workQueue = new ArrayList<>();

    public CompletableFuture<Void> enqueueWork(Runnable work) {
        workQueue.add(work);
        return CompletableFuture.completedFuture(null);
    }

    public void drainWorkQueue() {
        for (Runnable r : workQueue) {
            r.run();
        }
        workQueue.clear();
    }
}
