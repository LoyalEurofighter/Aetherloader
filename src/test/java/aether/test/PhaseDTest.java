package aether.test;

import aether.core.hooks.MinecraftCoreHooks;
import aether.core.json.JsonParser;
import aether.runtime.ClientRenderBridge;
import aether.runtime.HybridEventBus;
import aether.runtime.HybridNetworkRouter;
import aether.runtime.PackRepositoryBridge;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.registry.RegistryEntryAddedCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.FabricBlockSettings;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class PhaseDTest {

    public interface ManaStorage {
        int getMana();
        void addMana(int delta);
    }

    @FunctionalInterface
    public interface CustomStageCallback {
        void onStage(String stage);
    }

    public record PingPacket(int seq, String note) {}

    public static void main(String[] args) throws Exception {
        testMilestone17RegistryUnification();
        testMilestone18ResourceAndDataPacks();
        testMilestone19HybridNetworking();
        testMilestone20FabricApiTier1();
        testMilestone21FabricApiTier2();
        testMilestone22ForgeEventsAndCapabilities();
        testMilestone23ClientRenderingCompatibility();
        System.out.println("PASS: PhaseDTest all 7 milestones (M17-M23) passed");
    }

    private static void testMilestone17RegistryUnification() {
        BuiltInRegistries.unfreezeAll();
        ResourceLocation crystalId = ResourceLocation.of("fabricmod", "crystal_block");
        Object crystalBlock = "FabricCrystalBlock";
        Registry.register(BuiltInRegistries.BLOCK, crystalId, crystalBlock);

        assertTrue(crystalBlock.equals(ForgeRegistries.BLOCKS.getValue(crystalId)),
                "ForgeRegistries.BLOCKS should observe Fabric BuiltInRegistries.BLOCK entry");
        assertTrue(crystalId.equals(ForgeRegistries.BLOCKS.getKey(crystalBlock)),
                "Reverse key lookup failed");

        IEventBus modBus = IEventBus.wrap(new HybridEventBus());
        DeferredRegister<Object> items = DeferredRegister.create(ForgeRegistries.ITEMS, "forgemod");
        RegistryObject<Object> ruby = items.register("ruby", () -> "ForgeRubyItem");
        modBus.addListener(RegisterEvent.class, ev ->
                ev.register(ForgeRegistries.Keys.ITEMS, helper -> helper.register("forgemod:emerald_sword", "ForgeEmeraldSword")));
        items.register(modBus);

        assertTrue(ruby.isPresent() && "ForgeRubyItem".equals(ruby.get()), "DeferredRegister item not bound");
        assertTrue("ForgeRubyItem".equals(BuiltInRegistries.ITEM.get(ResourceLocation.of("forgemod", "ruby"))),
                "BuiltInRegistries.ITEM should see DeferredRegister entry");
        assertTrue("ForgeEmeraldSword".equals(BuiltInRegistries.ITEM.get(ResourceLocation.of("forgemod", "emerald_sword"))),
                "BuiltInRegistries.ITEM should see RegisterEvent entry");

        BuiltInRegistries.freezeAll();
        boolean threwFrozen = false;
        try {
            Registry.register(BuiltInRegistries.ITEM, ResourceLocation.of("badmod", "late"), "LateItem");
        } catch (IllegalStateException expected) {
            threwFrozen = true;
        }
        assertTrue(threwFrozen, "Frozen registry should reject direct vanilla register");

        BuiltInRegistries.unfreezeAll();
        Registry.register(BuiltInRegistries.ITEM, ResourceLocation.of("goodmod", "late_unfrozen"), "UnfrozenItem");
        assertTrue(BuiltInRegistries.ITEM.containsKey(ResourceLocation.of("goodmod", "late_unfrozen")),
                "Unfrozen registry should accept registrations");
    }

    private static void testMilestone18ResourceAndDataPacks() throws Exception {
        Path tempRoot = Files.createTempDirectory("aether-m18-packs");
        try {
            Path basePack = tempRoot.resolve("base");
            Path overridePack = tempRoot.resolve("override");
            Files.createDirectories(basePack.resolve("assets/hybrid/lang"));
            Files.createDirectories(basePack.resolve("data/hybrid/tags/items"));
            Files.createDirectories(basePack.resolve("data/hybrid/tags/blocks"));
            Files.createDirectories(basePack.resolve("data/hybrid/recipes"));
            Files.createDirectories(overridePack.resolve("assets/hybrid/lang"));
            Files.createDirectories(overridePack.resolve("data/hybrid/tags/items"));
            Files.createDirectories(overridePack.resolve("data/hybrid/tags/blocks"));

            Files.writeString(basePack.resolve("assets/hybrid/lang/en_us.json"),
                    "{\"item.hybrid.ruby\":\"Base Ruby\",\"item.hybrid.sapphire\":\"Sapphire\"}");
            Files.writeString(overridePack.resolve("assets/hybrid/lang/en_us.json"),
                    "{\"item.hybrid.ruby\":\"Aether Ruby\",\"item.hybrid.emerald\":\"Emerald\"}");

            Files.writeString(basePack.resolve("data/hybrid/tags/items/gems.json"),
                    "{\"replace\":false,\"values\":[\"forgemod:ruby\",\"fabricmod:sapphire\"]}");
            Files.writeString(overridePack.resolve("data/hybrid/tags/items/gems.json"),
                    "{\"replace\":false,\"values\":[\"hybrid:amethyst\",\"forgemod:ruby\"]}");

            Files.writeString(basePack.resolve("data/hybrid/tags/blocks/mineable.json"),
                    "{\"replace\":false,\"values\":[\"minecraft:stone\"]}");
            Files.writeString(overridePack.resolve("data/hybrid/tags/blocks/mineable.json"),
                    "{\"replace\":true,\"values\":[\"fabricmod:crystal_block\"]}");

            Files.writeString(basePack.resolve("data/hybrid/recipes/ruby.json"), "{\"type\":\"minecraft:crafting_shaped\"}");

            PackRepositoryBridge repo = PackRepositoryBridge.get();
            repo.addPack("base_mod", basePack, 10);
            repo.addPack("override_mod", overridePack, 20);

            Map<String, String> lang = repo.getMergedLang("hybrid", "en_us");
            assertTrue("Aether Ruby".equals(lang.get("item.hybrid.ruby")), "Higher priority pack should override lang key");
            assertTrue("Sapphire".equals(lang.get("item.hybrid.sapphire")), "Base lang key missing after merge");
            assertTrue("Emerald".equals(lang.get("item.hybrid.emerald")), "Override lang key missing");

            List<String> gems = repo.getMergedTag("hybrid", "items/gems");
            assertTrue(gems.equals(List.of("forgemod:ruby", "fabricmod:sapphire", "hybrid:amethyst")),
                    "Unexpected additive tag merge: " + gems);

            List<String> mineable = repo.getMergedTag("hybrid", "blocks/mineable");
            assertTrue(mineable.equals(List.of("fabricmod:crystal_block")),
                    "replace=true should drop prior values: " + mineable);

            byte[] tagJsonBytes = repo.getResource("data/hybrid/tags/items/gems.json");
            Map<String, Object> parsedTag = JsonParser.parseObject(new String(tagJsonBytes, StandardCharsets.UTF_8));
            assertTrue(parsedTag.get("values") instanceof List<?> list && list.size() == 3,
                    "getResource should return merged tag JSON");

            assertTrue(repo.getResource("data/hybrid/recipes/ruby.json") != null, "Recipe JSON missing");

            AtomicBoolean reloadListenerFired = new AtomicBoolean();
            long beforeReloads = MinecraftCoreHooks.resourceReloadsObserved();
            repo.addReloadListener(() -> reloadListenerFired.set(true));
            repo.reload();
            assertTrue(reloadListenerFired.get(), "PackRepositoryBridge reload listener did not fire");
            assertTrue(MinecraftCoreHooks.resourceReloadsObserved() == beforeReloads + 1,
                    "MinecraftCoreHooks reload counter mismatch");
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private static void testMilestone19HybridNetworking() {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(300).writeBoolean(true).writeUtf("hybrid-payload")
                .writeResourceLocation(ResourceLocation.of("hybrid", "sync"));
        FriendlyByteBuf copy = PacketByteBufs.copy(buf);
        assertTrue(copy.readVarInt() == 300, "VarInt mismatch");
        assertTrue(copy.readBoolean(), "Boolean mismatch");
        assertTrue("hybrid-payload".equals(copy.readUtf()), "UTF mismatch");
        assertTrue(ResourceLocation.of("hybrid", "sync").equals(copy.readResourceLocation()), "ResourceLocation mismatch");

        ResourceLocation forgeChanId = ResourceLocation.of("forgemod", "net");
        SimpleChannel channel = NetworkRegistry.newSimpleChannel(
                forgeChanId, () -> "1", "1"::equals, "1"::equals);
        AtomicReference<String> forgeServerGot = new AtomicReference<>();
        AtomicReference<String> forgeClientGot = new AtomicReference<>();

        channel.registerMessage(
                0,
                PingPacket.class,
                (pkt, out) -> out.writeInt(pkt.seq()).writeUtf(pkt.note()),
                in -> new PingPacket(in.readInt(), in.readUtf()),
                (pkt, ctxSup) -> {
                    var ctx = ctxSup.get();
                    ctx.enqueueWork(() -> {
                        if (ctx.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                            forgeServerGot.set(pkt.seq() + ":" + pkt.note());
                            channel.sendToClient(new PingPacket(pkt.seq() + 1, "pong"), "Player1");
                        } else {
                            forgeClientGot.set(pkt.seq() + ":" + pkt.note());
                        }
                    });
                    ctx.setPacketHandled(true);
                });

        channel.sendToServer(new PingPacket(41, "ping"));
        assertTrue("41:ping".equals(forgeServerGot.get()), "Forge SimpleChannel C2S failed");
        assertTrue("42:pong".equals(forgeClientGot.get()), "Forge SimpleChannel S2C reply failed");

        ResourceLocation fabricChanId = ResourceLocation.of("fabricmod", "echo");
        AtomicReference<String> fabricServerGot = new AtomicReference<>();
        AtomicReference<String> fabricClientGot = new AtomicReference<>();

        ServerPlayNetworking.registerGlobalReceiver(fabricChanId, (server, player, handler, in, responder) -> {
            String msg = in.readUtf();
            fabricServerGot.set(msg);
            FriendlyByteBuf reply = PacketByteBufs.create().writeUtf("ack:" + msg);
            responder.sendPacket(fabricChanId, reply);
        });
        ClientPlayNetworking.registerGlobalReceiver(fabricChanId, (client, handler, in, responder) ->
                fabricClientGot.set(in.readUtf()));

        ClientPlayNetworking.send(fabricChanId, PacketByteBufs.create().writeUtf("hello-aether"));
        assertTrue("hello-aether".equals(fabricServerGot.get()), "Fabric C2S failed");
        assertTrue("ack:hello-aether".equals(fabricClientGot.get()), "Fabric S2C reply failed");
        assertTrue(HybridNetworkRouter.get().hasServerReceiver(forgeChanId), "Router missing Forge server receiver");
        assertTrue(HybridNetworkRouter.get().hasClientReceiver(fabricChanId), "Router missing Fabric client receiver");
    }

    private static void testMilestone20FabricApiTier1() {
        Event<CustomStageCallback> custom = EventFactory.createArrayBacked(
                CustomStageCallback.class,
                listeners -> stage -> {
                    for (CustomStageCallback l : listeners) {
                        l.onStage(stage);
                    }
                });
        List<String> observed = new ArrayList<>();
        custom.register(s -> observed.add("A:" + s));
        custom.register(s -> observed.add("B:" + s));
        custom.invoker().onStage("init");
        assertTrue(observed.equals(List.of("A:init", "B:init")), "EventFactory dispatch failed");

        AtomicBoolean reloaded = new AtomicBoolean();
        ResourceManagerHelper.get(ResourceManagerHelper.ResourceType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return ResourceLocation.of("fabricmod", "assets_listener");
                    }

                    @Override
                    public void onResourceManagerReload(Object resourceManager) {
                        reloaded.set(resourceManager instanceof PackRepositoryBridge);
                    }
                });
        ResourceManagerHelper.get(ResourceManagerHelper.ResourceType.CLIENT_RESOURCES).reloadAll(null);
        assertTrue(reloaded.get(), "ResourceManagerHelper reload listener failed");

        AtomicReference<ResourceLocation> addedBlockId = new AtomicReference<>();
        RegistryEntryAddedCallback.event(BuiltInRegistries.BLOCK).register((rawId, id, entry) ->
                addedBlockId.set(id));
        BuiltInRegistries.unfreezeAll();
        ResourceLocation obsidianGlass = ResourceLocation.of("fabricmod", "obsidian_glass");
        Registry.register(BuiltInRegistries.BLOCK, obsidianGlass, "ObsidianGlassBlock");
        assertTrue(obsidianGlass.equals(addedBlockId.get()), "RegistryEntryAddedCallback did not fire");

        ResourceKey<Object> buildingTab = ResourceKey.create(
                BuiltInRegistries.CREATIVE_MODE_TAB.key(),
                ResourceLocation.of("minecraft", "building_blocks"));
        ItemGroupEvents.modifyEntriesEvent(buildingTab).register(entries -> {
            entries.add("ObsidianGlassBlock");
            entries.addAfter("ObsidianGlassBlock", "ForgeRubyItem");
        });
        List<Object> tabItems = ItemGroupEvents.buildEntries(buildingTab);
        assertTrue(tabItems.equals(List.of("ObsidianGlassBlock", "ForgeRubyItem")), "ItemGroupEvents ordering failed");

        AtomicBoolean cmdRegistered = new AtomicBoolean();
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            if ("RootDispatcher".equals(dispatcher) && "DEDICATED".equals(env)) {
                cmdRegistered.set(true);
            }
        });
        CommandRegistrationCallback.EVENT.invoker().register("RootDispatcher", "RegAccess", "DEDICATED");
        assertTrue(cmdRegistered.get(), "CommandRegistrationCallback failed");
    }

    private static void testMilestone21FabricApiTier2() {
        List<String> renderPhases = new ArrayList<>();
        WorldRenderEvents.START.register(ctx -> renderPhases.add("START:" + ctx.tickDelta()));
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> renderPhases.add("ENTITIES:" + ctx.world()));
        WorldRenderEvents.END.register(ctx -> renderPhases.add("END:" + ctx.camera()));
        WorldRenderEvents.WorldRenderContext ctx = new WorldRenderEvents.WorldRenderContext("Overworld", 0.5f, "MainCam");
        WorldRenderEvents.START.invoker().onStart(ctx);
        WorldRenderEvents.AFTER_ENTITIES.invoker().afterEntities(ctx);
        WorldRenderEvents.END.invoker().onEnd(ctx);
        assertTrue(renderPhases.equals(List.of("START:0.5", "ENTITIES:Overworld", "END:MainCam")),
                "WorldRenderEvents failed: " + renderPhases);

        Renderer indigoShim = () -> "aether_indigo";
        RendererAccess.INSTANCE.registerRenderer(indigoShim);
        assertTrue(RendererAccess.INSTANCE.hasRenderer()
                && "aether_indigo".equals(RendererAccess.INSTANCE.getRenderer().id()),
                "RendererAccess failed");

        ResourceLocation extraModel = ResourceLocation.of("fabricmod", "block/glowing_rune");
        ModelLoadingPlugin.register(pluginCtx -> pluginCtx.addModels(extraModel));
        Set<ResourceLocation> extras = ModelLoadingPlugin.collectExtraModels();
        assertTrue(extras.contains(extraModel), "ModelLoadingPlugin failed");

        Object glassBlock = "TintedGlass";
        BlockRenderLayerMap.INSTANCE.putBlock(glassBlock, "translucent");
        assertTrue("translucent".equals(BlockRenderLayerMap.INSTANCE.getRenderLayer(glassBlock)),
                "BlockRenderLayerMap failed");

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !"invincible".equals(entity));
        assertTrue(!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage("invincible", "fall", 5.0f),
                "ALLOW_DAMAGE veto failed");
        assertTrue(ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage("zombie", "sword", 5.0f),
                "ALLOW_DAMAGE allow failed");

        AtomicBoolean afterDeathCalled = new AtomicBoolean();
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, src) -> afterDeathCalled.set(true));
        ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath("zombie", "sword");
        assertTrue(afterDeathCalled.get(), "AFTER_DEATH callback failed");

        FabricBlockSettings settings = FabricBlockSettings.create()
                .strength(3.0f, 6.0f).luminance(12).requiresTool().nonOpaque();
        assertTrue(settings.hardness() == 3.0f && settings.resistance() == 6.0f
                && settings.luminance() == 12 && settings.isRequiresTool() && !settings.isOpaque(),
                "FabricBlockSettings values mismatch");
    }

    private static void testMilestone22ForgeEventsAndCapabilities() {
        Capability<ManaStorage> manaCap = CapabilityManager.get(new CapabilityToken<>() {});
        Capability<ManaStorage> manaCapAgain = CapabilityManager.get(new CapabilityToken<>() {});
        assertTrue(manaCap == manaCapAgain && manaCap.getName().contains("ManaStorage"),
                "CapabilityManager should return canonical Capability instance");

        HybridEventBus bus = new HybridEventBus();
        IEventBus forgeBus = IEventBus.wrap(bus);
        MinecraftForge.attachBus(forgeBus);

        AtomicReference<LazyOptional<ManaStorage>> createdHolder = new AtomicReference<>();
        forgeBus.register(new Object() {
            @SubscribeEvent
            public void onAttach(AttachCapabilitiesEvent<Object> ev) {
                LazyOptional<ManaStorage> capOpt = LazyOptional.of(() -> new ManaStorage() {
                    private int mana = 50;
                    @Override public int getMana() { return mana; }
                    @Override public void addMana(int delta) { mana += delta; }
                });
                createdHolder.set(capOpt);
                ev.addCapability(ResourceLocation.of("forgemod", "mana"), new ICapabilityProvider() {
                    @Override
                    public <T> LazyOptional<T> getCapability(Capability<T> cap, Object side) {
                        return cap == manaCap ? capOpt.cast() : LazyOptional.empty();
                    }
                });
            }
        });

        AttachCapabilitiesEvent<Object> attachEv = new AttachCapabilitiesEvent<>(Object.class, "PlayerEntity");
        forgeBus.post(attachEv);
        ICapabilityProvider attached = attachEv.getCapabilities().get(ResourceLocation.of("forgemod", "mana"));
        assertTrue(attached != null, "Capability provider not attached");
        LazyOptional<ManaStorage> resolved = attached.getCapability(manaCap);
        assertTrue(resolved.isPresent() && resolved.orElse(null).getMana() == 50, "LazyOptional resolve failed");
        resolved.ifPresent(m -> m.addMana(25));
        assertTrue(resolved.orElse(null).getMana() == 75, "Capability mutation failed");
        createdHolder.get().invalidate();
        assertTrue(!resolved.isPresent(), "Invalidated LazyOptional should not be present");

        AtomicInteger playerBaseEvents = new AtomicInteger();
        AtomicBoolean hurtCanceled = new AtomicBoolean();
        AtomicBoolean breakCanceled = new AtomicBoolean();
        forgeBus.addListener(PlayerEvent.class, ev -> playerBaseEvents.incrementAndGet());
        forgeBus.addListener(LivingEvent.LivingHurtEvent.class, ev -> {
            ev.setAmount(ev.getAmount() * 0.5f);
            ev.setCanceled(true);
        });
        forgeBus.addListener(BlockEvent.BreakEvent.class, ev -> {
            ev.setExpToDrop(10);
            ev.setCanceled(true);
        });

        forgeBus.post(new PlayerEvent.PlayerLoggedInEvent("Steve"));
        PlayerEvent.BreakSpeed breakSpeed = new PlayerEvent.BreakSpeed("Steve", "stone", 1.5f, "0,64,0");
        breakSpeed.setNewSpeed(3.0f);
        forgeBus.post(breakSpeed);
        assertTrue(playerBaseEvents.get() == 2 && breakSpeed.getNewSpeed() == 3.0f,
                "PlayerEvent hierarchy dispatch failed");

        LivingEvent.LivingHurtEvent hurt = new LivingEvent.LivingHurtEvent("Steve", "lava", 10.0f);
        hurtCanceled.set(forgeBus.post(hurt));
        assertTrue(hurtCanceled.get() && hurt.getAmount() == 5.0f, "LivingHurtEvent failed");

        BlockEvent.BreakEvent breakEv = new BlockEvent.BreakEvent("Overworld", "1,64,1", "diamond_ore", "Steve");
        breakCanceled.set(forgeBus.post(breakEv));
        assertTrue(breakCanceled.get() && breakEv.getExpToDrop() == 10, "BlockEvent.BreakEvent failed");

        EntityJoinLevelEvent joinEv = new EntityJoinLevelEvent("Zombie", "Overworld");
        joinEv.setCanceled(true);
        assertTrue(forgeBus.post(joinEv), "EntityJoinLevelEvent cancel failed");

        AtomicInteger levelEvents = new AtomicInteger();
        forgeBus.addListener(LevelEvent.class, ev -> levelEvents.incrementAndGet());
        forgeBus.post(new LevelEvent.Load("Overworld"));
        forgeBus.post(new LevelEvent.Save("Overworld"));
        forgeBus.post(new LevelEvent.Unload("Overworld"));
        assertTrue(levelEvents.get() == 3, "LevelEvent hierarchy dispatch failed");
    }

    private static void testMilestone23ClientRenderingCompatibility() {
        ClientRenderBridge bridge = ClientRenderBridge.get();
        ResourceLocation modelId = ResourceLocation.of("hybrid", "block/prism_glass");
        bridge.registerModel(modelId, new ClientRenderBridge.BakedModelAdapter(
                modelId, "VanillaBakedModel", true, true, true));
        ClientRenderBridge.BakedModelAdapter adapter = bridge.getModel(modelId);
        assertTrue(adapter != null && adapter.fabricBakedModel() && adapter.useAmbientOcclusion(),
                "ClientRenderBridge model registration failed");

        Object forgeLeavesBlock = "ForgeAutumnLeaves";
        bridge.setRenderType(forgeLeavesBlock, "cutout_mipped");
        assertTrue("translucent".equals(bridge.getRenderType("TintedGlass")),
                "Fabric BlockRenderLayerMap lookup via ClientRenderBridge failed");
        assertTrue("cutout_mipped".equals(bridge.getRenderType(forgeLeavesBlock)),
                "Forge renderType lookup via ClientRenderBridge failed");
        assertTrue("solid".equals(bridge.getRenderType("DefaultStone")),
                "Default renderType fallback should be solid");

        AtomicBoolean vanillaRebuilt = new AtomicBoolean();
        AtomicReference<String> sodiumHooked = new AtomicReference<>();
        bridge.registerChunkRebuildListener((cx, cy, cz, models) ->
                sodiumHooked.set(cx + "," + cy + "," + cz + ":" + models.contains(modelId)));
        bridge.onChunkRebuild(2, 1, -3, () -> vanillaRebuilt.set(true));

        assertTrue(vanillaRebuilt.get(), "Vanilla chunk rebuild runnable did not run");
        assertTrue("2,1,-3:true".equals(sodiumHooked.get()), "Chunk rebuild listener mismatch: " + sodiumHooked.get());
        assertTrue(bridge.activeFabricRenderer() != null
                && "aether_indigo".equals(bridge.activeFabricRenderer().id()),
                "Active Fabric renderer missing from ClientRenderBridge");
    }

    private static void deleteRecursively(Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : walk.sorted((a, b) -> b.compareTo(a)).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
