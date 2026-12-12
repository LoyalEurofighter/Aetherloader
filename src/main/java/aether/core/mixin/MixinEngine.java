package aether.core.mixin;

import aether.core.discovery.ModMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MixinEngine {

    public enum InjectionPoint {
        HEAD,
        RETURN
    }

    public record Hook(
            String targetClass,
            String targetMethod,
            String targetDescriptor,
            InjectionPoint point,
            String hookOwnerInternalName,
            String hookMethodName
    ) {}

    private static final Pattern HOOK_OBJECT = Pattern.compile("\\{([^{}]*)}", Pattern.DOTALL);
    private static final Pattern JSON_KV = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<Hook>> hooksByClass = new ConcurrentHashMap<>();

    public void loadMixinConfigs(List<ModMetadata> mods) throws IOException {
        for (ModMetadata mod : mods) {
            if (mod.mixinConfigs().isEmpty()) {
                continue;
            }
            try (JarFile jar = new JarFile(mod.jarPath().toFile())) {
                for (String configPath : mod.mixinConfigs()) {
                    JarEntry entry = jar.getJarEntry(configPath);
                    if (entry == null) {
                        continue;
                    }
                    String json;
                    try (InputStream in = jar.getInputStream(entry)) {
                        json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    parseAndRegisterConfig(json);
                }
            }
        }
    }

    private void parseAndRegisterConfig(String json) {
        int hooksIdx = json.indexOf("\"hooks\"");
        if (hooksIdx < 0) {
            return;
        }
        String sub = json.substring(hooksIdx);
        Matcher objMatcher = HOOK_OBJECT.matcher(sub);
        while (objMatcher.find()) {
            Map<String, String> fields = new HashMap<>();
            Matcher kv = JSON_KV.matcher(objMatcher.group(1));
            while (kv.find()) {
                fields.put(kv.group(1), kv.group(2));
            }
            String targetClass = fields.get("targetClass");
            String targetMethod = fields.get("targetMethod");
            String targetDesc = fields.get("targetDescriptor");
            String point = fields.getOrDefault("point", "HEAD");
            String hookOwner = fields.get("hookOwner");
            String hookMethod = fields.get("hookMethod");
            if (targetClass != null && targetMethod != null && targetDesc != null && hookOwner != null && hookMethod != null) {
                registerHook(new Hook(
                        targetClass,
                        targetMethod,
                        targetDesc,
                        InjectionPoint.valueOf(point.toUpperCase()),
                        hookOwner,
                        hookMethod
                ));
            }
        }
    }

    public void registerHook(Hook hook) {
        hooksByClass
                .computeIfAbsent(hook.targetClass(), _ -> new CopyOnWriteArrayList<>())
                .add(hook);
    }

    public boolean hasHooks(String className) {
        List<Hook> hooks = hooksByClass.get(className);
        return hooks != null && !hooks.isEmpty();
    }

    public String fingerprint(String className) {
        List<Hook> hooks = hooksByClass.get(className);
        if (hooks == null || hooks.isEmpty()) {
            return "no-hooks";
        }
        StringBuilder sb = new StringBuilder();
        for (Hook h : hooks) {
            sb.append(h.targetMethod()).append(h.targetDescriptor())
                    .append('@').append(h.point())
                    .append("->").append(h.hookOwnerInternalName()).append('#').append(h.hookMethodName()).append(';');
        }
        return sb.toString();
    }

    public byte[] transform(String className, byte[] classBytes) {
        List<Hook> hooks = hooksByClass.get(className);
        if (hooks == null || hooks.isEmpty()) {
            return classBytes;
        }

        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(classBytes);

        ClassTransform fullTransform = (classBuilder, classElement) -> {
            if (classElement instanceof java.lang.classfile.MethodModel methodModel) {
                String mName = methodModel.methodName().stringValue();
                String mDesc = methodModel.methodType().stringValue();
                List<Hook> matching = hooks.stream()
                        .filter(h -> h.targetMethod().equals(mName) && h.targetDescriptor().equals(mDesc))
                        .toList();
                if (!matching.isEmpty()) {
                    List<Hook> headHooks = matching.stream().filter(h -> h.point() == InjectionPoint.HEAD).toList();
                    List<Hook> returnHooks = matching.stream().filter(h -> h.point() == InjectionPoint.RETURN).toList();

                    CodeTransform methodCodeTransform = new CodeTransform() {
                        private boolean headInjected = false;

                        @Override
                        public void accept(java.lang.classfile.CodeBuilder builder, CodeElement element) {
                            if (!headInjected) {
                                headInjected = true;
                                for (Hook h : headHooks) {
                                    builder.invokestatic(
                                            ClassDesc.ofInternalName(h.hookOwnerInternalName()),
                                            h.hookMethodName(),
                                            MethodTypeDesc.ofDescriptor("()V")
                                    );
                                }
                            }
                            if (element instanceof ReturnInstruction) {
                                for (Hook h : returnHooks) {
                                    builder.invokestatic(
                                            ClassDesc.ofInternalName(h.hookOwnerInternalName()),
                                            h.hookMethodName(),
                                            MethodTypeDesc.ofDescriptor("()V")
                                    );
                                }
                            }
                            builder.with(element);
                        }
                    };
                    classBuilder.transformMethod(methodModel, java.lang.classfile.MethodTransform.transformingCode(methodCodeTransform));
                    return;
                }
            }
            classBuilder.with(classElement);
        };

        return cf.transformClass(model, fullTransform);
    }
}
