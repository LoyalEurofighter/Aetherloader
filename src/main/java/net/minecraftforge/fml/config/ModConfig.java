package net.minecraftforge.fml.config;

import aether.core.config.TomlConfigIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ModConfig {

    public enum Type {
        COMMON("common"),
        CLIENT("client"),
        SERVER("server");

        private final String extension;

        Type(String extension) {
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }
    }

    private final Type type;
    private final String modId;
    private final String fileName;
    private final Map<String, Object> values = new LinkedHashMap<>();

    public ModConfig(Type type, String modId) {
        this(type, modId, modId + "-" + type.extension() + ".toml");
    }

    public ModConfig(Type type, String modId, String fileName) {
        this.type = type;
        this.modId = modId;
        this.fileName = fileName;
    }

    public Type getType() {
        return type;
    }

    public String getModId() {
        return modId;
    }

    public String getFileName() {
        return fileName;
    }

    public void set(String key, Object value) {
        values.put(key, value);
    }

    public Object get(String key) {
        return values.get(key);
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrDefault(String key, T defaultValue) {
        Object val = values.get(key);
        return val != null ? (T) val : defaultValue;
    }

    public Map<String, Object> asMap() {
        return values;
    }

    public void load(Path configDir) throws IOException {
        Path file = configDir.resolve(fileName);
        if (Files.isRegularFile(file)) {
            values.putAll(TomlConfigIO.loadFile(file));
        } else {
            save(configDir);
        }
    }

    public void save(Path configDir) throws IOException {
        TomlConfigIO.saveFile(configDir.resolve(fileName), values);
    }
}
