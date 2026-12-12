package aether.test;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.core.mapping.MappingTable;
import aether.core.profile.StartupProfiler;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

public final class Milestones5To6Test {

    public static void main(String[] args) throws Exception {
        Path emptyMods = Files.createTempDirectory("aether-m5-m6");
        AetherLauncher.BootReport report = new AetherLauncher().launch(emptyMods, new MappingTable());

        AtomicInteger fabricStartingCalls = new AtomicInteger();
        AtomicInteger forgeStartingCalls = new AtomicInteger();
        AtomicInteger fabricTickCalls = new AtomicInteger();

        ServerLifecycleEvents.SERVER_STARTING.register(server -> fabricStartingCalls.incrementAndGet());
        ServerTickEvents.START_SERVER_TICK.register(fabricTickCalls::incrementAndGet);
        MinecraftForge.EVENT_BUS.register(new Object() {
            @SubscribeEvent
            public void onServerStarting(ServerStartingEvent event) {
                forgeStartingCalls.incrementAndGet();
            }
        });

        MinecraftForge.EVENT_BUS.post(new ServerStartingEvent("MockDedicatedServer"));
        MinecraftForge.EVENT_BUS.post(new TickEvent.ServerTickEvent(TickEvent.Phase.START));

        if (fabricStartingCalls.get() != 1 || forgeStartingCalls.get() != 1) {
            throw new AssertionError("Expected both Fabric and Forge SERVER_STARTING listeners to fire");
        }
        if (fabricTickCalls.get() != 1) {
            throw new AssertionError("Expected Fabric START_SERVER_TICK listener to fire");
        }

        BootstrapConfig parsed = BootstrapConfig.parseArgs(new String[]{"--profile", "--side", "server"});
        if (!parsed.profile() || parsed.side() != BootstrapConfig.Side.SERVER) {
            throw new AssertionError("Expected --profile and --side server to parse correctly");
        }

        String profileText = StartupProfiler.formatReport(report);
        if (!profileText.contains("AETHER LOADER STARTUP PROFILE") || !profileText.contains("JVM Heap Used")) {
            throw new AssertionError("StartupProfiler output missing expected fields");
        }

        System.out.println("=== MILESTONES 5 AND 6 VERIFICATION PASSED ===");
        System.out.print(profileText);
    }
}
