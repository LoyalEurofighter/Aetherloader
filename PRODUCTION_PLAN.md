# Aether Loader — Complete 20-Milestone Production Plan (Milestones 7–26)

Milestones 0–6 established the core engine (parallel Virtual-Thread discovery/indexing, JDK 25 `ClassFile` remapping, SHA-256 disk cache, basic Mixin/AW engines, and minimal API shims).

The 20 milestones below cover **every remaining engineering layer** required to boot real, unmodified **Minecraft 1.20.1** modpacks combining real CurseForge/Modrinth **Fabric** and **Forge** mods.

---

## Phase A — Real Minecraft 1.20.1 Launch & Full Bytecode Remapping

### Milestone 7 — Real Minecraft 1.20.1 Launch Wrapper & Library Resolver
- Parse Mojang `1.20.1.json` version manifest, resolve/index all required library JARs (Guava, Gson, Netty, LWJGL, Authlib, DataFixerUpper, Log4j) and LWJGL native libraries.
- **Gate:** Boot an unmodified `minecraft_server-1.20.1.jar` (`--nogui`) and `minecraft-1.20.1.jar` client through `AetherMain` with zero mods.

### Milestone 8 — Inheritance-Aware Bytecode Remapper (Intermediary ↔ Official ↔ SRG)
- Build a class hierarchy graph across Minecraft + all mods so overridden methods/fields from superclasses and interfaces remap accurately.
- Remap class headers, superclasses, interfaces, method/field declarations, `invokedynamic` (`LambdaMetafactory`) bootstrap handles, annotations, and generic signatures.
- **Gate:** Remap 10 real 1.20.1 Fabric + Forge mod JARs with zero `NoSuchMethodError` / `NoClassDefFoundError` on Minecraft symbols.

---

## Phase B — Full SpongePowered Mixin & Access Transformation

### Milestone 9 — Mixin Annotation Processor & Refmap Remapper
- Parse `@Mixin(value/targets/priority)`, remap `*.refmap.json` entries into the target runtime namespace, and resolve `@Shadow`, `@Unique`, and `@Final` members.
- **Gate:** Load and validate real Mixin classes from 5 real 1.20.1 mods without class-loading errors.

### Milestone 10 — Full `@Inject` Engine
- Implement `@At` target selectors (`HEAD`, `TAIL`, `RETURN`, `INVOKE`, `FIELD`, `LINE`), `CallbackInfo` / `CallbackInfoReturnable` instantiation, cancellable early-return bytecode generation, and `LocalCapture`.
- **Gate:** Execute real `@Inject` Mixins that cancel or modify return values on Minecraft 1.20.1 methods.

### Milestone 11 — `@Redirect`, `@ModifyArg`, `@ModifyVariable`, `@ModifyConstant` & `@Overwrite`
- Implement bytecode rewriting for call-site redirection, argument/variable/constant interception, and method replacement with conflict detection.
- **Gate:** Pass unit and integration tests covering all 5 Mixin injector types on real bytecode.

### Milestone 12 — `@Accessor`, `@Invoker` & MixinExtras
- Generate synthetic getter/setter/invoker bridge methods for `@Accessor` and `@Invoker` interfaces.
- Support MixinExtras annotations (`@WrapOperation`, `@WrapWithCondition`, `@ModifyExpressionValue`, `@Local`) used by modern 1.20.1 mods.
- **Gate:** Boot real 1.20.1 mods that depend on MixinExtras and `@Accessor`/`@Invoker`.

### Milestone 13 — Full Access Widener & Access Transformer Spec
- Support Fabric `extendable` (remove `final` on classes/methods), `mutable` (remove `final` on fields), transitive wideners, and Forge `accesstransformer.cfg` wildcards (`*`, `+f`, `-f`) with inheritance propagation.
- **Gate:** Widen private/final Minecraft 1.20.1 internals required by real optimization mods without `IllegalAccessError`.

---

## Phase C — Full Fabric Loader & Forge FML Runtime

### Milestone 14 — Complete `net.fabricmc.loader` Spec
- Support Jar-in-Jar (`jars` in `fabric.mod.json`), full SemVer dependency/conflict/breaks solver (`depends`, `recommends`, `breaks`, `conflicts`), `ModContainer.findPath`, `EntrypointContainer`, and `LanguageAdapter` (Kotlin/Java).
- **Gate:** Discover, extract, and resolve a real 50-mod Fabric modpack with nested Jar-in-Jar libraries.

### Milestone 15 — Complete Forge FML & ModConfig Lifecycle
- Support Forge `META-INF/jarjar/metadata.json` nested JARs, `FMLCommonSetupEvent`, `FMLClientSetupEvent`, `InterModEnqueueEvent`, `InterModProcessEvent`, `ModLoadingContext`, `DistExecutor`, and `ModConfig` (TOML config loading/saving).
- **Gate:** Boot real Forge mods that read TOML configs and register `FMLCommonSetupEvent` listeners.

### Milestone 16 — Minecraft 1.20.1 Core Hook Injection
- Inject Aether's internal Mixin hooks directly into `minecraft-1.20.1.jar` (`MinecraftServer`, `Minecraft`, `BuiltInRegistries`, `PackRepository`, `Connection`) to drive lifecycle, tick, registry, and resource events.
- **Gate:** Real `minecraft_server-1.20.1.jar` fires `ServerStartingEvent`, `ServerStartedEvent`, and `ServerTickEvent` into both Fabric and Forge listeners.

---

## Phase D — Registries, Resources, Networking & Mod APIs

### Milestone 17 — Real Minecraft 1.20.1 Registry Unification
- Hook `BuiltInRegistries` / `MappedRegistry` unfreezing, bridge Forge `RegisterEvent`, `IForgeRegistry`, `ForgeRegistries`, and `DeferredRegister` bidirectionally with Fabric `Registry.register(...)`.
- **Gate:** A real Fabric content mod and a real Forge content mod both register custom items/blocks into a real 1.20.1 world.

### Milestone 18 — Unified Resource & Data Pack Pipeline
- Hook `UnifiedResourceMerger` into Minecraft 1.20.1's `PackRepository` so `assets/` (models, textures, lang, sounds) and `data/` (recipes, loot tables, tags, worldgen) from both Fabric and Forge JARs load seamlessly.
- **Gate:** Custom recipes, tags, and translations from both Fabric and Forge mods work in-game.

### Milestone 19 — Hybrid Networking Bridge
- Bridge Forge `NetworkRegistry` / `SimpleChannel` and Fabric `ServerPlayNetworking` / `ClientPlayNetworking` over Minecraft 1.20.1's `CustomPayload` packets (`FriendlyByteBuf`).
- **Gate:** Client-to-server and server-to-client modded packets round-trip cleanly on both loaders.

### Milestone 20 — Fabric API Tier-1 Modules
- Implement or adapt `fabric-api-base`, `fabric-lifecycle-events-v1`, `fabric-resource-loader-v0`, `fabric-networking-api-v1`, `fabric-registry-sync-v0`, `fabric-item-group-api-v1`, and `fabric-command-api-v2`.
- **Gate:** Real Fabric mods depending on core Fabric API modules boot without `ClassNotFoundException`.

### Milestone 21 — Fabric API Tier-2 Modules
- Implement or adapt `fabric-rendering-v1`, `fabric-renderer-api-v1`, `fabric-model-loading-api-v1`, `fabric-blockrenderlayer-v1`, `fabric-entity-events-v1`, and `fabric-object-builder-api-v1`.
- **Gate:** Real Fabric client/content mods render custom blocks, items, and entities cleanly.

### Milestone 22 — Forge Core Events & Capability System
- Implement Forge `Capability` / `ICapabilityProvider` / `AttachCapabilitiesEvent`, plus core `MinecraftForge.EVENT_BUS` events (`PlayerEvent`, `LivingEvent`, `LevelEvent`, `BlockEvent`, `EntityJoinLevelEvent`).
- **Gate:** Real Forge tech/magic/gameplay mods using Capabilities and world events run without errors.

### Milestone 23 — Client Rendering & Optimization Mod Compatibility
- Bridge `BakedModel` / `FabricBakedModel` adapters and chunk-rebuild hooks so client rendering mods (e.g., Sodium / Embeddium / Iris-style renderers) coexist cleanly.
- **Gate:** Real 1.20.1 client renders a modded world with custom block models and transparent render layers.

---

## Phase E — Real-World Verification, Optimization & Distribution

### Milestone 24 — Real 1.20.1 Dedicated Server Integration Test
- Boot real `minecraft_server-1.20.1.jar` with 5 real Fabric + 5 real Forge mods, generate a world, tick 100 server ticks, and shut down cleanly with zero uncaught exceptions.

### Milestone 25 — Real 1.20.1 Client Integration Test
- Boot real `minecraft-1.20.1.jar` client with real Fabric + Forge content & optimization mods, load into a world, and verify GUI, items, blocks, and recipes.

### Milestone 26 — Production Optimization, Memory Deduplication & Launcher Installer
- Add whole-JAR persistent remapped cache with SHA-256 invalidation, safe parallel mod construction, blockstate/string memory deduplication, and an automated installer for Prism Launcher / MultiMC / Official Minecraft Launcher.
- **Gate:** Measurably faster cold/warm boot times and lower heap usage than Forge + Sinytra Connector on the same 1.20.1 modpack.
