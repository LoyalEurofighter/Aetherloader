# Aether Loader

A zero-dependency, pure-JDK 25 hybrid Minecraft mod loader designed to load **Fabric** and **Forge / NeoForge** mods together in a single modpack with minimal startup overhead.

## Architecture

- **Parallel Mod Discovery (`aether.core.discovery`)**: Uses JDK 25 Virtual Threads to scan mod JARs in parallel, parsing `fabric.mod.json` (Fabric) and `META-INF/mods.toml` / `META-INF/neoforge.mods.toml` (Forge/NeoForge), then resolves dependencies via topological sort.
- **Native Bytecode Remapper (`aether.core.mapping`)**: Uses JDK 25's built-in `java.lang.classfile` API (no ASM dependency) to remap class, method, and field descriptors across Intermediary, SRG, and Mojang namespaces on the fly, backed by a lock-free cache.
- **Parallel-Capable ClassLoader (`aether.core.classloader`)**: Loads classes from both Fabric and Forge JARs with lazy bytecode transformation and `ConcurrentHashMap` caching.
- **Fabric & Forge Bridges (`aether.bridge.fabric`, `aether.bridge.forge`)**: Provides compatibility shims (`ModInitializer`, `@Mod`, `HybridEventBus`, `UnifiedRegistry`) so Fabric and Forge mods can boot and interoperate in the same runtime.

## Build & Run

```bash
./build.sh
```
