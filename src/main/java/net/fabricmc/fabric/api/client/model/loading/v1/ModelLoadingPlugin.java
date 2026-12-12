package net.fabricmc.fabric.api.client.model.loading.v1;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

@FunctionalInterface
public interface ModelLoadingPlugin {

    final class Holder {
        private static final CopyOnWriteArrayList<ModelLoadingPlugin> PLUGINS = new CopyOnWriteArrayList<>();

        private Holder() {}
    }

    final class Context {
        private final Set<ResourceLocation> extraModels = new LinkedHashSet<>();

        public void addModels(ResourceLocation... ids) {
            Collections.addAll(extraModels, ids);
        }

        public void addModels(Collection<? extends ResourceLocation> ids) {
            extraModels.addAll(ids);
        }

        public Set<ResourceLocation> addedModels() {
            return Collections.unmodifiableSet(extraModels);
        }
    }

    void onInitializeModelLoader(Context pluginContext);

    static void register(ModelLoadingPlugin plugin) {
        Holder.PLUGINS.add(plugin);
    }

    static List<ModelLoadingPlugin> registeredPlugins() {
        return List.copyOf(Holder.PLUGINS);
    }

    static Set<ResourceLocation> collectExtraModels() {
        Context ctx = new Context();
        for (ModelLoadingPlugin plugin : Holder.PLUGINS) {
            plugin.onInitializeModelLoader(ctx);
        }
        return ctx.addedModels();
    }
}
