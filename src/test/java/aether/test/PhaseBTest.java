package aether.test;

import aether.core.access.AccessWidenerEngine;
import aether.core.mapping.ClassHierarchyGraph;
import aether.core.mapping.MappingTable;
import aether.core.mixin.MixinEngine;
import aether.core.mixin.MixinProcessor;
import aether.core.mixin.RefmapTable;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class PhaseBTest {

    public static final class MixinHooks {
        public static final AtomicInteger wrapCondCount = new AtomicInteger();

        public static void onComputeHead(CallbackInfoReturnable<Integer> cir) {
            cir.setReturnValue(999);
        }

        public static int redirectedAdd(int a, int b) {
            return a * b;
        }

        public static int doubleArg(int x) {
            return x * 2;
        }

        public static int addTen(int v) {
            return v + 10;
        }

        public static int replaceConst() {
            return 777;
        }

        public static int overwriteBody(int x) {
            return x + 1000;
        }

        public static int modExpr(int orig) {
            return orig + 5;
        }

        public static boolean allowCondition() {
            return wrapCondCount.incrementAndGet() > 1;
        }

        public static Object wrapAdd(int a, Operation<Integer> orig) {
            return orig.call(a + 1, 10);
        }

        public static int baseAdd(int a, int b) {
            return a + b;
        }

        public static void sideEffect() {
            wrapCondCount.addAndGet(100);
        }
    }

    public interface TargetAccessor {
        int getSecretValue();
        int callHiddenCalc(int x);
    }

    @Mixin(targets = "aether.test.PhaseBTest$DummyTarget", priority = 900)
    public static class SampleAnnotatedMixin {
        @Shadow @Final private int secretValue;
        @Unique private int extraFlag;

        @Inject(method = "targetRef", at = @At("HEAD"), cancellable = true)
        public static void onTargetRef(CallbackInfoReturnable<Integer> cir) {
            cir.setReturnValue(123);
        }

        @Redirect(method = "redirectSource", at = @At(value = "INVOKE", target = "Laether/test/PhaseBTest$MixinHooks;baseAdd(II)I"))
        public static int redir(int a, int b) {
            return a * b;
        }

        @ModifyArg(method = "argSource", at = @At(value = "INVOKE", target = "Laether/test/PhaseBTest$MixinHooks;baseAdd(II)I"), index = 0)
        public static int modArg(int x) {
            return x + 1;
        }

        @ModifyVariable(method = "varSource", at = @At("HEAD"), index = 1)
        public static int modVar(int v) {
            return v + 2;
        }

        @ModifyConstant(method = "constSource", constant = @Constant(intValue = 42))
        public static int modConst(int orig) {
            return 84;
        }

        @Overwrite
        public static int overwriteSource(int v) {
            return v;
        }

        @WrapOperation(method = "wrapSource", at = @At(value = "INVOKE", target = "Laether/test/PhaseBTest$MixinHooks;baseAdd(II)I"))
        public static Object wrap(int a, Operation<Integer> op) {
            return op.call(a, 1);
        }

        @WrapWithCondition(method = "condSource", at = @At(value = "INVOKE", target = "Laether/test/PhaseBTest$MixinHooks;sideEffect()V"))
        public static boolean cond() {
            return false;
        }

        @ModifyExpressionValue(method = "exprSource", at = @At(value = "INVOKE", target = "Laether/test/PhaseBTest$MixinHooks;baseAdd(II)I"))
        public static int expr(int val) {
            return val + 1;
        }
    }

    public static void main(String[] args) throws Exception {
        testRefmapAndAnnotationProcessor();
        testAllMixinTransformersAndAccessorInvoker();
        testOverwriteConflict();
        testFullAccessWidenerAndAccessTransformer();
        System.out.println("=== PHASE B (MILESTONES 9-13) VERIFICATION PASSED ===");
    }

    private static void testRefmapAndAnnotationProcessor() throws Exception {
        RefmapTable refmap = RefmapTable.parse("""
                {
                  "mappings": {
                    "aether/test/PhaseBTest$SampleAnnotatedMixin": {
                      "targetRef": "Lnet/minecraft/class_10;method_20()I"
                    }
                  }
                }
                """);
        MappingTable table = new MappingTable();
        table.mapClass("net/minecraft/class_10", "net/minecraft/Dummy");
        table.mapMethod("net/minecraft/class_10", "method_20", "()I", "computeValue");

        byte[] mixinBytes = SampleAnnotatedMixin.class.getResourceAsStream("PhaseBTest$SampleAnnotatedMixin.class").readAllBytes();
        MixinProcessor.ParsedMixin parsed = MixinProcessor.processClassBytes(mixinBytes, refmap, table, null);
        if (parsed.priority() != 900 || parsed.shadows().size() != 1 || parsed.uniqueMembers().size() != 1) {
            throw new AssertionError("MixinProcessor failed to parse metadata/shadows/uniques: " + parsed);
        }
        boolean foundRemappedCompute = parsed.hooks().stream()
                .anyMatch(h -> h.kind() == MixinEngine.Kind.INJECT && h.targetMethod().equals("computeValue") && h.cancellable());
        if (!foundRemappedCompute) {
            throw new AssertionError("Expected Refmap + MappingTable to resolve targetRef -> computeValue");
        }
        if (parsed.hooks().size() < 9) {
            throw new AssertionError("Expected all 9 annotated hooks in SampleAnnotatedMixin, got " + parsed.hooks().size());
        }
    }

    private static void testAllMixinTransformersAndAccessorInvoker() throws Exception {
        String targetDot = "aether.test.PhaseBTest$DynamicTarget";
        String targetInternal = targetDot.replace('.', '/');
        String hooksInternal = MixinHooks.class.getName().replace('.', '/');
        String accessorInternal = TargetAccessor.class.getName().replace('.', '/');

        byte[] raw = ClassFile.of().build(ClassDesc.of(targetDot), cb -> {
            cb.withFlags(0x0001);
            cb.withField("secretValue", ClassDesc.ofDescriptor("I"), fb -> fb.withFlags(0x0012));
            cb.withMethodBody("<init>", MethodTypeDesc.ofDescriptor("()V"), 0x0001, code -> {
                code.aload(0);
                code.invokespecial(ClassDesc.of("java.lang.Object"), "<init>", MethodTypeDesc.ofDescriptor("()V"));
                code.aload(0);
                code.ldc(55);
                code.putfield(ClassDesc.ofInternalName(targetInternal), "secretValue", ClassDesc.ofDescriptor("I"));
                code.return_();
            });
            cb.withMethodBody("hiddenCalc", MethodTypeDesc.ofDescriptor("(I)I"), 0x0002, code -> {
                code.iload(1);
                code.ldc(3);
                code.imul();
                code.ireturn();
            });
            cb.withMethodBody("cancellableMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(42);
                code.ireturn();
            });
            cb.withMethodBody("redirectMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(3);
                code.ldc(4);
                code.invokestatic(ClassDesc.ofInternalName(hooksInternal), "baseAdd", MethodTypeDesc.ofDescriptor("(II)I"));
                code.ireturn();
            });
            cb.withMethodBody("modifyArgMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(5);
                code.ldc(1);
                code.invokestatic(ClassDesc.ofInternalName(hooksInternal), "baseAdd", MethodTypeDesc.ofDescriptor("(II)I"));
                code.ireturn();
            });
            cb.withMethodBody("modifyVarMethod", MethodTypeDesc.ofDescriptor("(I)I"), 0x0009, code -> {
                code.iload(0);
                code.ireturn();
            });
            cb.withMethodBody("modifyConstMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(100);
                code.ireturn();
            });
            cb.withMethodBody("overwriteMethod", MethodTypeDesc.ofDescriptor("(I)I"), 0x0009, code -> {
                code.iload(0);
                code.ireturn();
            });
            cb.withMethodBody("modifyExprMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(10);
                code.ldc(20);
                code.invokestatic(ClassDesc.ofInternalName(hooksInternal), "baseAdd", MethodTypeDesc.ofDescriptor("(II)I"));
                code.ireturn();
            });
            cb.withMethodBody("wrapCondMethod", MethodTypeDesc.ofDescriptor("()V"), 0x0009, code -> {
                code.invokestatic(ClassDesc.ofInternalName(hooksInternal), "sideEffect", MethodTypeDesc.ofDescriptor("()V"));
                code.return_();
            });
            cb.withMethodBody("wrapOpMethod", MethodTypeDesc.ofDescriptor("()I"), 0x0009, code -> {
                code.ldc(7);
                code.ldc(2);
                code.invokestatic(ClassDesc.ofInternalName(hooksInternal), "baseAdd", MethodTypeDesc.ofDescriptor("(II)I"));
                code.ireturn();
            });
        });

        MixinEngine engine = new MixinEngine();
        engine.registerHook(new MixinEngine.Hook(targetDot, "cancellableMethod", "()I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.INJECT,
                hooksInternal, "onComputeHead", "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", true, "", "", "", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "redirectMethod", "()I", MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.REDIRECT,
                hooksInternal, "redirectedAdd", "(II)I", false, hooksInternal, "baseAdd", "(II)I", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "modifyArgMethod", "()I", MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.MODIFY_ARG,
                hooksInternal, "doubleArg", "(I)I", false, hooksInternal, "baseAdd", "(II)I", 0, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "modifyVarMethod", "(I)I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.MODIFY_VARIABLE,
                hooksInternal, "addTen", "(I)I", false, "", "", "", 0, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "modifyConstMethod", "()I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.MODIFY_CONSTANT,
                hooksInternal, "replaceConst", "()I", false, "", "", "", -1, -1, "I:100", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "overwriteMethod", "(I)I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.OVERWRITE,
                hooksInternal, "overwriteBody", "(I)I", false, "", "", "", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "modifyExprMethod", "()I", MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.MODIFY_EXPRESSION_VALUE,
                hooksInternal, "modExpr", "(I)I", false, hooksInternal, "baseAdd", "(II)I", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "wrapCondMethod", "()V", MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.WRAP_WITH_CONDITION,
                hooksInternal, "allowCondition", "()Z", false, hooksInternal, "sideEffect", "()V", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "wrapOpMethod", "()I", MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.WRAP_OPERATION,
                hooksInternal, "wrapAdd", "(ILcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Ljava/lang/Object;", false, hooksInternal, "baseAdd", "(II)I", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "getSecretValue", "()I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.ACCESSOR,
                accessorInternal, "getSecretValue", "()I", false, targetInternal, "secretValue", "", -1, -1, "", 1000));
        engine.registerHook(new MixinEngine.Hook(targetDot, "callHiddenCalc", "(I)I", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.INVOKER,
                accessorInternal, "callHiddenCalc", "(I)I", false, targetInternal, "hiddenCalc", "(I)I", -1, -1, "", 1000));

        byte[] transformed = engine.transform(targetDot, raw);
        ClassLoader cl = new ClassLoader(PhaseBTest.class.getClassLoader()) {
            Class<?> define() {
                return defineClass(targetDot, transformed, 0, transformed.length);
            }
        };
        @SuppressWarnings("unchecked")
        Class<?> loaded = ((Class<?>) cl.getClass().getDeclaredMethod("define").invoke(cl));

        if ((int) loaded.getMethod("cancellableMethod").invoke(null) != 999) {
            throw new AssertionError("@Inject cancellable CallbackInfoReturnable failed");
        }
        if ((int) loaded.getMethod("redirectMethod").invoke(null) != 12) {
            throw new AssertionError("@Redirect failed");
        }
        if ((int) loaded.getMethod("modifyArgMethod").invoke(null) != 11) {
            throw new AssertionError("@ModifyArg failed");
        }
        if ((int) loaded.getMethod("modifyVarMethod", int.class).invoke(null, 5) != 15) {
            throw new AssertionError("@ModifyVariable failed");
        }
        if ((int) loaded.getMethod("modifyConstMethod").invoke(null) != 777) {
            throw new AssertionError("@ModifyConstant failed");
        }
        if ((int) loaded.getMethod("overwriteMethod", int.class).invoke(null, 7) != 1007) {
            throw new AssertionError("@Overwrite failed");
        }
        if ((int) loaded.getMethod("modifyExprMethod").invoke(null) != 35) {
            throw new AssertionError("@ModifyExpressionValue failed");
        }
        MixinHooks.wrapCondCount.set(0);
        loaded.getMethod("wrapCondMethod").invoke(null);
        if (MixinHooks.wrapCondCount.get() != 1) {
            throw new AssertionError("@WrapWithCondition should have skipped sideEffect on false");
        }
        loaded.getMethod("wrapCondMethod").invoke(null);
        if (MixinHooks.wrapCondCount.get() != 102) {
            throw new AssertionError("@WrapWithCondition should have executed sideEffect on true");
        }
        if ((int) loaded.getMethod("wrapOpMethod").invoke(null) != 18) {
            throw new AssertionError("@WrapOperation failed");
        }

        TargetAccessor acc = (TargetAccessor) loaded.getDeclaredConstructor().newInstance();
        if (acc.getSecretValue() != 55) {
            throw new AssertionError("@Accessor failed: got " + acc.getSecretValue());
        }
        if (acc.callHiddenCalc(4) != 12) {
            throw new AssertionError("@Invoker failed: got " + acc.callHiddenCalc(4));
        }
    }

    private static void testOverwriteConflict() {
        MixinEngine engine = new MixinEngine();
        engine.registerHook(new MixinEngine.Hook("a.B", "foo", "()V", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.OVERWRITE,
                "m1", "foo", "()V", false, "", "", "", -1, -1, "", 1000));
        boolean threw = false;
        try {
            engine.registerHook(new MixinEngine.Hook("a.B", "foo", "()V", MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.OVERWRITE,
                    "m2", "foo", "()V", false, "", "", "", -1, -1, "", 1000));
        } catch (IllegalStateException expected) {
            threw = true;
        }
        if (!threw) {
            throw new AssertionError("Expected @Overwrite conflict exception");
        }
    }

    private static void testFullAccessWidenerAndAccessTransformer() throws Exception {
        ClassHierarchyGraph graph = new ClassHierarchyGraph();
        graph.register("test/aw/SubClass", "test/aw/BaseClass", List.of());

        AccessWidenerEngine aw = new AccessWidenerEngine();
        aw.attachHierarchy(graph);
        aw.parseFabricAccessWidener("""
                accessWidener v2 named
                extendable class test/aw/BaseClass
                mutable field test/aw/BaseClass lockedField I
                """);
        aw.parseForgeAccessTransformer("""
                public-f test.aw.BaseClass *() # all methods public non-final
                """);

        byte[] baseRaw = ClassFile.of().build(ClassDesc.of("test.aw.BaseClass"), cb -> {
            cb.withFlags(0x0010);
            cb.withField("lockedField", ClassDesc.ofDescriptor("I"), fb -> fb.withFlags(0x0012));
            cb.withMethodBody("lockedMethod", MethodTypeDesc.ofDescriptor("()V"), 0x0012, code -> code.return_());
        });
        byte[] subRaw = ClassFile.of().build(ClassDesc.of("test.aw.SubClass"), cb -> {
            cb.withFlags(0x0001);
            cb.withSuperclass(ClassDesc.of("test.aw.BaseClass"));
            cb.withMethodBody("lockedMethod", MethodTypeDesc.ofDescriptor("()V"), 0x0012, code -> code.return_());
        });

        byte[] baseWidened = aw.transform("test.aw.BaseClass", baseRaw);
        byte[] subWidened = aw.transform("test.aw.SubClass", subRaw);

        ClassLoader cl = new ClassLoader(PhaseBTest.class.getClassLoader()) {
            Class<?> define(String name, byte[] b) {
                return defineClass(name, b, 0, b.length);
            }
        };
        var defineM = cl.getClass().getDeclaredMethod("define", String.class, byte[].class);
        Class<?> baseCls = (Class<?>) defineM.invoke(cl, "test.aw.BaseClass", baseWidened);
        Class<?> subCls = (Class<?>) defineM.invoke(cl, "test.aw.SubClass", subWidened);

        if (Modifier.isFinal(baseCls.getModifiers()) || !Modifier.isPublic(baseCls.getModifiers())) {
            throw new AssertionError("extendable class failed");
        }
        Field f = baseCls.getDeclaredField("lockedField");
        if (Modifier.isFinal(f.getModifiers())) {
            throw new AssertionError("mutable field failed to clear final");
        }
        if (Modifier.isFinal(subCls.getDeclaredMethod("lockedMethod").getModifiers())
                || !Modifier.isPublic(subCls.getDeclaredMethod("lockedMethod").getModifiers())) {
            throw new AssertionError("inheritance propagation of access transformer failed on SubClass.lockedMethod");
        }
    }
}
