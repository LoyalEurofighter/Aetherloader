# Aether Loader — Roadmap to Real Minecraft 1.20.1 Hybrid Modpacks

This roadmap defines the concrete, verifiable milestones from the current core engine to booting real off-the-shelf **Minecraft 1.20.1** modpacks containing both **Fabric** and **Forge** mods with high performance.

---

## Milestone 0 — Core Engine Foundation *(Completed)*
- [x] Parallel Virtual-Thread JAR discovery (`fabric.mod.json`, `META-INF/mods.toml`, `META-INF/neoforge.mods.toml`) + topological dependency sort
- [x] Parallel Virtual-Thread O(1) class & resource indexing (`AetherClassLoader`)
- [x] Zero-dependency JDK 25 `java.lang.classfile` Tiny v2 bytecode remapper
- [x] Persistent SHA-256 disk cache (`BytecodeDiskCache`) — 4.7x warm-boot speedup on 100-mod benchmark
- [x] Basic Mixin JSON config loader + `HEAD`/`RETURN` bytecode injection (`MixinEngine`)
- [x] Client/server CLI bootstrap (`AetherMain`), executable `aether-loader.jar`, and GitHub Actions CI

---

## Milestone 1 — Real `net.fabricmc.*` & `net.minecraftforge.*` Loader API Shims *(Completed)*
**Goal:** Binary compatibility with real Fabric and Forge mod entrypoints and loader APIs.
- [x] Implement `net.fabricmc.api.ModInitializer`, `ClientModInitializer`, `DedicatedServerModInitializer`, `EnvType`, `Environment`
- [x] Implement `net.fabricmc.loader.api.FabricLoader`, `ModContainer`, `ModMetadata`, `Version`
- [x] Implement `net.minecraftforge.fml.common.Mod`, `FMLJavaModLoadingContext`, `net.minecraftforge.eventbus.api.IEventBus`, `Event`, `SubscribeEvent`
- [x] Support `@Mod` annotation scanning directly from JAR bytecode (so Forge mods don't need a custom `mainClass` field in `mods.toml`)
- **Pass/Fail Gate:** Boot unmodified 1.20.1 Fabric and Forge test mods compiled against real `net.fabricmc.*` and `net.minecraftforge.*` imports.

---

## Milestone 2 — Full 1.20.1 Mapping Chain (Mojang ↔ Intermediary ↔ SRG) *(Completed)*
**Goal:** Remap real 1.20.1 Fabric (Intermediary) and Forge (SRG) mod bytecode into a single unified runtime namespace.
- [x] Add parsers for 1.20.1 Mojang ProGuard `.txt` and Forge `TSRG2` mappings alongside Tiny v2
- [x] Build unified mapping graph (`Intermediary -> Runtime` and `SRG -> Runtime`)
- [x] Extend `BytecodeRemapper` to remap class headers, superclasses, interfaces, method/field declarations, annotations, generic signatures, `invokedynamic` lambdas, and Mixin refmaps
- **Pass/Fail Gate:** Remap real 1.20.1 mod JARs with zero `NoSuchMethodError` or `NoClassDefFoundError` on Minecraft symbols.

---

## Milestone 3 — Full Mixin, Access Widener & Access Transformer Support *(Completed)*
**Goal:** Run real mods that patch Minecraft classes without conflicts.
- [x] Support `@Mixin`, `@Inject` (with `CallbackInfo` / `CallbackInfoReturnable`), `@Redirect`, `@ModifyArg`, `@Shadow`, `@Accessor`, `@Invoker`
- [x] Parse and apply Fabric `*.accesswidener` and Forge `META-INF/accesstransformer.cfg` (widening `private`/`final` access flags at class-load time)
- [x] Add Mixin conflict detector and deterministic priority ordering
- **Pass/Fail Gate:** Boot real 1.20.1 Mixin-heavy mods (e.g., optimization/QoL mods) cleanly on a 1.20.1 server JAR.

---

## Milestone 4 — Unified Registry, Resource Pack & Tag Bridge *(Completed)*
**Goal:** Let Fabric and Forge content mods register items, blocks, entities, recipes, and textures together.
- [x] Bridge Forge `DeferredRegister` / `RegisterEvent` and Fabric `Registry.register(...)` onto Minecraft 1.20.1 registries
- [x] Merge `assets/` and `data/` from both Fabric and Forge JARs into Minecraft's `PackRepository`
- **Pass/Fail Gate:** A real Fabric content mod and a real Forge content mod both load and register custom items/blocks visible in-game.

---

## Milestone 5 — Core Fabric API & Forge Event Bus Compatibility *(Completed)*
**Goal:** Support the standard event and networking hooks used by most 1.20.1 mods.
- [x] Bridge core `MinecraftForge.EVENT_BUS` events (server tick, level load, player join, living entity, block break)
- [x] Bridge core Fabric API modules (`fabric-lifecycle-events-v1`, `fabric-networking-api-v1`, `fabric-resource-loader-v0`, `fabric-item-group-api-v1`)
- **Pass/Fail Gate:** Boot a 10+ mod real 1.20.1 Fabric + Forge modpack on a real 1.20.1 Minecraft server and client.

---

## Milestone 6 — Production Optimization & Profiling *(Completed)*
**Goal:** Beat stock hybrid loaders on startup time and memory footprint.
- [x] Persistent whole-JAR remapping cache with SHA-256 invalidation
- [x] Parallel mod discovery, indexing, and safe-phase initialization
- [x] Startup flamegraph / phase timing report (`--profile`)
- **Pass/Fail Gate:** Measurably faster cold & warm startup and lower heap usage than stock Forge + Connector on the same 1.20.1 modpack.

---

## Recommended Burnrate Execution Strategy
- **Milestones 1–2 (Multi-file API shims & parsers):** Use `Orchestrator (Neon)` for low-quota multi-file implementation + test loops.
- **Milestone 3 (Full Mixin / Access Widener bytecode engine):** Use `Gemini 4 Neon (high)` (or `/boost` for tricky bytecode verification bugs).
- **Milestones 4–6 (Parallel subsystems):** Split into `/swarm` slices once interfaces are locked, and run `/compact` between milestones.
