package aether.core.classloader;

import aether.core.access.AccessWidenerEngine;
import aether.core.cache.BytecodeDiskCache;
import aether.core.discovery.ModMetadata;
import aether.core.mapping.BytecodeRemapper;
import aether.core.mixin.MixinEngine;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

public final class AetherClassLoader extends ClassLoader implements Closeable {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private record JarLocation(JarFile jarFile, JarEntry entry, Path jarPath, String ownerId, boolean remap) {}

    private final ConcurrentHashMap<String, JarLocation> classIndex = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, JarLocation> resourceIndex = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<JarFile> openJars = new CopyOnWriteArrayList<>();
    private final BytecodeRemapper remapper;
    private final MixinEngine mixinEngine;
    private final AccessWidenerEngine accessWidener;
    private final BytecodeDiskCache diskCache;

    public AetherClassLoader(
            ClassLoader parent,
            BytecodeRemapper remapper,
            MixinEngine mixinEngine,
            AccessWidenerEngine accessWidener,
            BytecodeDiskCache diskCache
    ) {
        super("AetherClassLoader", parent);
        this.remapper = remapper;
        this.mixinEngine = mixinEngine;
        this.accessWidener = accessWidener;
        this.diskCache = diskCache;
    }

    public void indexMods(List<ModMetadata> mods) throws IOException {
        if (mods.isEmpty()) {
            return;
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<Void>> tasks = mods.stream()
                    .map(mod -> (Callable<Void>) () -> {
                        indexJar(mod.jarPath(), mod.id(), true);
                        remapper.hierarchy().indexJar(mod.jarPath());
                        return null;
                    })
                    .toList();
            for (Future<Void> f : executor.invokeAll(tasks)) {
                f.get();
            }
        } catch (Exception e) {
            throw new IOException("Parallel mod JAR indexing failed", e);
        }
    }

    public void indexGameJar(Path gameJar) throws IOException {
        if (gameJar != null && Files.isRegularFile(gameJar)) {
            indexJar(gameJar, "minecraft", false);
            remapper.hierarchy().indexJar(gameJar);
        }
    }

    public void indexLibraryJars(List<Path> libraryJars) throws IOException {
        if (libraryJars == null || libraryJars.isEmpty()) {
            return;
        }
        List<Path> existing = libraryJars.stream()
                .filter(p -> p != null && Files.isRegularFile(p))
                .toList();
        if (existing.isEmpty()) {
            return;
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<Void>> tasks = existing.stream()
                    .map(jar -> (Callable<Void>) () -> {
                        indexJar(jar, "lib:" + jar.getFileName(), false);
                        return null;
                    })
                    .toList();
            for (Future<Void> f : executor.invokeAll(tasks)) {
                f.get();
            }
        } catch (Exception e) {
            throw new IOException("Parallel manifest library JAR indexing failed", e);
        }
    }

    public void indexLibraryDir(Path libsDir) throws IOException {
        if (libsDir == null || !Files.isDirectory(libsDir)) {
            return;
        }
        List<Path> jars;
        try (Stream<Path> stream = Files.walk(libsDir)) {
            jars = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .toList();
        }
        if (jars.isEmpty()) {
            return;
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<Void>> tasks = jars.stream()
                    .map(jar -> (Callable<Void>) () -> {
                        indexJar(jar, "lib:" + jar.getFileName(), false);
                        return null;
                    })
                    .toList();
            for (Future<Void> f : executor.invokeAll(tasks)) {
                f.get();
            }
        } catch (Exception e) {
            throw new IOException("Parallel library JAR indexing failed", e);
        }
    }

    private void indexJar(Path jarPath, String ownerId, boolean remap) throws IOException {
        JarFile jar = new JarFile(jarPath.toFile());
        openJars.add(jar);
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            JarLocation loc = new JarLocation(jar, entry, jarPath, ownerId, remap);
            if (name.endsWith(".class")) {
                String className = name.substring(0, name.length() - 6).replace('/', '.');
                classIndex.putIfAbsent(className, loc);
            } else {
                resourceIndex.putIfAbsent(name, loc);
            }
        }
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        JarLocation location = classIndex.get(name);
        if (location == null) {
            throw new ClassNotFoundException(name);
        }
        try (InputStream in = location.jarFile().getInputStream(location.entry())) {
            byte[] raw = in.readAllBytes();
            boolean needsTransform = location.remap() || mixinEngine.hasHooks(name) || accessWidener.affects(name);
            byte[] finalBytes;
            if (!needsTransform) {
                finalBytes = raw;
            } else {
                String fingerprint = (location.remap() ? "remap:" : "noremap:")
                        + (accessWidener.affects(name) ? "aw:" : "noaw:")
                        + mixinEngine.fingerprint(name);
                byte[] cached = diskCache.get(name, raw, fingerprint);
                if (cached != null) {
                    finalBytes = cached;
                } else {
                    byte[] step1 = location.remap() ? remapper.remapClassBytes(name, raw) : raw;
                    byte[] step2 = accessWidener.transform(name, step1);
                    finalBytes = mixinEngine.transform(name, step2);
                    diskCache.put(name, raw, fingerprint, finalBytes);
                }
            }
            return defineClass(name, finalBytes, 0, finalBytes.length);
        } catch (IOException e) {
            throw new ClassNotFoundException("Failed to load class " + name + " from " + location.ownerId(), e);
        }
    }

    @Override
    protected URL findResource(String name) {
        JarLocation location = resourceIndex.get(name);
        if (location == null) {
            return null;
        }
        try {
            return URI.create("jar:" + location.jarPath().toUri() + "!/" + name).toURL();
        } catch (MalformedURLException e) {
            return null;
        }
    }

    public int indexedClassCount() {
        return classIndex.size();
    }

    @Override
    public void close() throws IOException {
        for (JarFile jar : openJars) {
            jar.close();
        }
        openJars.clear();
        classIndex.clear();
        resourceIndex.clear();
    }
}
