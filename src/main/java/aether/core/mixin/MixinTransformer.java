package aether.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Interfaces;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MixinTransformer {

    private static final ClassDesc CD_CALLBACK_INFO = ClassDesc.of("org.spongepowered.asm.mixin.injection.callback.CallbackInfo");
    private static final ClassDesc CD_CALLBACK_RETURNABLE = ClassDesc.of("org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable");
    private static final ClassDesc CD_OPERATION = ClassDesc.of("com.llamalad7.mixinextras.injector.wrapoperation.Operation");

    private MixinTransformer() {}

    public static byte[] transform(byte[] classBytes, List<MixinEngine.Hook> hooks) {
        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(classBytes);
        String ownerInternal = model.thisClass().asInternalName();

        Map<String, FieldModel> fieldsByName = new HashMap<>();
        Map<String, MethodModel> methodsByKey = new HashMap<>();
        for (FieldModel fm : model.fields()) {
            fieldsByName.put(fm.fieldName().stringValue(), fm);
        }
        for (MethodModel mm : model.methods()) {
            methodsByKey.put(mm.methodName().stringValue() + mm.methodType().stringValue(), mm);
        }

        List<MixinEngine.Hook> accessorHooks = hooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.ACCESSOR || h.kind() == MixinEngine.Kind.INVOKER)
                .toList();

        List<ClassDesc> addedInterfaces = new ArrayList<>();
        for (MixinEngine.Hook h : accessorHooks) {
            ClassDesc ifaceDesc = ClassDesc.ofInternalName(h.hookOwnerInternalName());
            if (!addedInterfaces.contains(ifaceDesc)) {
                addedInterfaces.add(ifaceDesc);
            }
        }

        ClassTransform classTransform = new ClassTransform() {
            private boolean sawInterfaces = false;

            @Override
            public void accept(ClassBuilder classBuilder, ClassElement classElement) {
                if (classElement instanceof Interfaces ifaces && !addedInterfaces.isEmpty()) {
                    sawInterfaces = true;
                    List<ClassDesc> combined = new ArrayList<>();
                    ifaces.interfaces().forEach(e -> combined.add(e.asSymbol()));
                    for (ClassDesc add : addedInterfaces) {
                        if (!combined.contains(add)) {
                            combined.add(add);
                        }
                    }
                    classBuilder.withInterfaceSymbols(combined);
                    return;
                }

                if (classElement instanceof MethodModel mm) {
                    String mName = mm.methodName().stringValue();
                    String mDesc = mm.methodType().stringValue();
                    List<MixinEngine.Hook> methodHooks = hooks.stream()
                            .filter(h -> h.kind() != MixinEngine.Kind.ACCESSOR && h.kind() != MixinEngine.Kind.INVOKER)
                            .filter(h -> h.targetMethod().equals(mName) && (h.targetDescriptor().isEmpty() || h.targetDescriptor().equals(mDesc)))
                            .toList();

                    if (!methodHooks.isEmpty()) {
                        MixinEngine.Hook overwrite = methodHooks.stream()
                                .filter(h -> h.kind() == MixinEngine.Kind.OVERWRITE)
                                .findFirst()
                                .orElse(null);

                        if (overwrite != null) {
                            classBuilder.withMethodBody(mName, MethodTypeDesc.ofDescriptor(mDesc), mm.flags().flagsMask(), cb -> emitOverwriteBody(cb, mm, overwrite));
                            return;
                        }

                        CodeTransform codeTransform = buildMethodCodeTransform(mm, methodHooks);
                        classBuilder.transformMethod(mm, MethodTransform.transformingCode(codeTransform));
                        return;
                    }
                }

                classBuilder.with(classElement);
            }

            @Override
            public void atEnd(ClassBuilder classBuilder) {
                if (!sawInterfaces && !addedInterfaces.isEmpty()) {
                    classBuilder.withInterfaceSymbols(addedInterfaces);
                }
                for (MixinEngine.Hook h : accessorHooks) {
                    if (h.kind() == MixinEngine.Kind.ACCESSOR) {
                        emitAccessorBridge(classBuilder, ownerInternal, h, fieldsByName.get(h.atTargetName()));
                    } else {
                        emitInvokerBridge(classBuilder, ownerInternal, h, methodsByKey);
                    }
                }
            }
        };

        return cf.transformClass(model, classTransform);
    }

    private static CodeTransform buildMethodCodeTransform(MethodModel mm, List<MixinEngine.Hook> methodHooks) {
        String methodName = mm.methodName().stringValue();
        MethodTypeDesc methodDesc = mm.methodTypeSymbol();
        boolean isStatic = (mm.flags().flagsMask() & 0x0008) != 0;

        List<MixinEngine.Hook> headHooks = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.INJECT && h.point() == MixinEngine.InjectionPoint.HEAD)
                .toList();
        List<MixinEngine.Hook> tailOrReturnHooks = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.INJECT
                        && (h.point() == MixinEngine.InjectionPoint.RETURN || h.point() == MixinEngine.InjectionPoint.TAIL))
                .toList();
        List<MixinEngine.Hook> invokeInjectHooks = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.INJECT && h.point() == MixinEngine.InjectionPoint.INVOKE)
                .toList();
        List<MixinEngine.Hook> fieldInjectHooks = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.INJECT && h.point() == MixinEngine.InjectionPoint.FIELD)
                .toList();
        List<MixinEngine.Hook> redirects = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.REDIRECT)
                .toList();
        List<MixinEngine.Hook> modifyArgs = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.MODIFY_ARG)
                .toList();
        List<MixinEngine.Hook> modifyVars = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.MODIFY_VARIABLE)
                .toList();
        List<MixinEngine.Hook> modifyConsts = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.MODIFY_CONSTANT)
                .toList();
        List<MixinEngine.Hook> modifyExprValues = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.MODIFY_EXPRESSION_VALUE)
                .toList();
        List<MixinEngine.Hook> wrapConditions = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.WRAP_WITH_CONDITION)
                .toList();
        List<MixinEngine.Hook> wrapOperations = methodHooks.stream()
                .filter(h -> h.kind() == MixinEngine.Kind.WRAP_OPERATION)
                .toList();

        return new CodeTransform() {
            private boolean headDone = false;
            private final Map<String, Integer> invokeCounts = new HashMap<>();
            private final Map<String, Integer> constCounts = new HashMap<>();

            @Override
            public void accept(CodeBuilder builder, CodeElement element) {
                if (!headDone) {
                    headDone = true;
                    for (MixinEngine.Hook h : modifyVars) {
                        if (h.point() == MixinEngine.InjectionPoint.HEAD && h.argOrVarIndex() >= 0) {
                            emitModifyVariable(builder, h, isStatic);
                        }
                    }
                    for (MixinEngine.Hook h : headHooks) {
                        emitInjectCall(builder, methodName, methodDesc, h);
                    }
                }

                if (element instanceof ConstantInstruction ci && !modifyConsts.isEmpty()) {
                    for (MixinEngine.Hook h : modifyConsts) {
                        if (matchesConstant(ci.constantValue(), h.constantMatch())) {
                            int count = constCounts.merge(h.constantMatch(), 1, Integer::sum) - 1;
                            if (h.ordinal() < 0 || h.ordinal() == count) {
                                emitModifyConstant(builder, ci, h);
                                return;
                            }
                        }
                    }
                }

                if (element instanceof FieldInstruction fi && !fieldInjectHooks.isEmpty()) {
                    for (MixinEngine.Hook h : fieldInjectHooks) {
                        if (matchesAtTarget(fi.owner().asInternalName(), fi.name().stringValue(), fi.type().stringValue(), h)) {
                            emitInjectCall(builder, methodName, methodDesc, h);
                        }
                    }
                }

                if (element instanceof InvokeInstruction inv) {
                    String key = inv.owner().asInternalName() + "#" + inv.name().stringValue() + inv.type().stringValue();

                    for (MixinEngine.Hook h : redirects) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            int count = invokeCounts.merge("R:" + key, 1, Integer::sum) - 1;
                            if (h.ordinal() < 0 || h.ordinal() == count) {
                                builder.invokestatic(
                                        ClassDesc.ofInternalName(h.hookOwnerInternalName()),
                                        h.hookMethodName(),
                                        MethodTypeDesc.ofDescriptor(h.hookMethodDescriptor())
                                );
                                return;
                            }
                        }
                    }

                    for (MixinEngine.Hook h : wrapOperations) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            emitWrapOperation(builder, inv, h);
                            return;
                        }
                    }

                    for (MixinEngine.Hook h : wrapConditions) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            emitWrapWithCondition(builder, inv, h);
                            return;
                        }
                    }

                    for (MixinEngine.Hook h : invokeInjectHooks) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            emitInjectCall(builder, methodName, methodDesc, h);
                        }
                    }

                    for (MixinEngine.Hook h : modifyArgs) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            emitModifyArgAndInvoke(builder, inv, h);
                            return;
                        }
                    }

                    for (MixinEngine.Hook h : modifyExprValues) {
                        if (matchesAtTarget(inv.owner().asInternalName(), inv.name().stringValue(), inv.type().stringValue(), h)) {
                            builder.with(element);
                            builder.invokestatic(
                                    ClassDesc.ofInternalName(h.hookOwnerInternalName()),
                                    h.hookMethodName(),
                                    MethodTypeDesc.ofDescriptor(h.hookMethodDescriptor())
                            );
                            return;
                        }
                    }
                }

                if (element instanceof StoreInstruction st && !modifyVars.isEmpty()) {
                    for (MixinEngine.Hook h : modifyVars) {
                        if (h.argOrVarIndex() == st.slot()) {
                            builder.invokestatic(
                                    ClassDesc.ofInternalName(h.hookOwnerInternalName()),
                                    h.hookMethodName(),
                                    MethodTypeDesc.ofDescriptor(h.hookMethodDescriptor())
                            );
                            builder.with(element);
                            return;
                        }
                    }
                }

                if (element instanceof ReturnInstruction) {
                    for (MixinEngine.Hook h : tailOrReturnHooks) {
                        emitInjectCall(builder, methodName, methodDesc, h);
                    }
                }

                builder.with(element);
            }
        };
    }

    private static void emitInjectCall(CodeBuilder builder, String methodName, MethodTypeDesc targetDesc, MixinEngine.Hook hook) {
        String hookDesc = hook.hookMethodDescriptor();
        if (hookDesc == null || hookDesc.equals("()V")) {
            builder.invokestatic(
                    ClassDesc.ofInternalName(hook.hookOwnerInternalName()),
                    hook.hookMethodName(),
                    MethodTypeDesc.ofDescriptor("()V")
            );
            return;
        }

        boolean returnsVoid = targetDesc.returnType().equals(ClassDesc.ofDescriptor("V"));
        ClassDesc cbClass = hookDesc.contains("CallbackInfoReturnable") ? CD_CALLBACK_RETURNABLE : CD_CALLBACK_INFO;
        int cbSlot = builder.allocateLocal(TypeKind.REFERENCE);

        builder.new_(cbClass);
        builder.dup();
        builder.ldc(methodName);
        builder.ldc(hook.cancellable() ? 1 : 0);
        builder.invokespecial(cbClass, "<init>", MethodTypeDesc.ofDescriptor("(Ljava/lang/String;Z)V"));
        builder.astore(cbSlot);

        builder.aload(cbSlot);
        builder.invokestatic(
                ClassDesc.ofInternalName(hook.hookOwnerInternalName()),
                hook.hookMethodName(),
                MethodTypeDesc.ofDescriptor(hookDesc)
        );

        if (hook.cancellable()) {
            builder.aload(cbSlot);
            builder.invokevirtual(cbClass, "isCancelled", MethodTypeDesc.ofDescriptor("()Z"));
            builder.ifThen(Opcode.IFNE, block -> {
                if (returnsVoid) {
                    block.return_();
                } else {
                    ClassDesc ret = targetDesc.returnType();
                    block.aload(cbSlot);
                    switch (ret.descriptorString()) {
                        case "I" -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValueI", MethodTypeDesc.ofDescriptor("()I"));
                            block.ireturn();
                        }
                        case "Z" -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValueZ", MethodTypeDesc.ofDescriptor("()Z"));
                            block.ireturn();
                        }
                        case "D" -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValueD", MethodTypeDesc.ofDescriptor("()D"));
                            block.dreturn();
                        }
                        case "J" -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValue", MethodTypeDesc.ofDescriptor("()Ljava/lang/Object;"));
                            block.checkcast(ClassDesc.of("java.lang.Number"));
                            block.invokevirtual(ClassDesc.of("java.lang.Number"), "longValue", MethodTypeDesc.ofDescriptor("()J"));
                            block.lreturn();
                        }
                        case "F" -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValue", MethodTypeDesc.ofDescriptor("()Ljava/lang/Object;"));
                            block.checkcast(ClassDesc.of("java.lang.Number"));
                            block.invokevirtual(ClassDesc.of("java.lang.Number"), "floatValue", MethodTypeDesc.ofDescriptor("()F"));
                            block.freturn();
                        }
                        default -> {
                            block.invokevirtual(CD_CALLBACK_RETURNABLE, "getReturnValue", MethodTypeDesc.ofDescriptor("()Ljava/lang/Object;"));
                            block.checkcast(ret);
                            block.areturn();
                        }
                    }
                }
            });
        }
    }

    private static void emitModifyArgAndInvoke(CodeBuilder builder, InvokeInstruction inv, MixinEngine.Hook hook) {
        MethodTypeDesc targetType = inv.typeSymbol();
        int paramCount = targetType.parameterCount();
        int targetArgIndex = hook.argOrVarIndex() < 0 ? paramCount - 1 : hook.argOrVarIndex();
        if (targetArgIndex < 0 || targetArgIndex >= paramCount) {
            builder.with(inv);
            return;
        }
        int[] argSlots = new int[paramCount];
        for (int i = paramCount - 1; i >= 0; i--) {
            TypeKind tk = TypeKind.from(targetType.parameterType(i));
            argSlots[i] = builder.allocateLocal(tk);
            builder.storeLocal(tk, argSlots[i]);
        }
        for (int i = 0; i < paramCount; i++) {
            TypeKind tk = TypeKind.from(targetType.parameterType(i));
            builder.loadLocal(tk, argSlots[i]);
            if (i == targetArgIndex) {
                builder.invokestatic(
                        ClassDesc.ofInternalName(hook.hookOwnerInternalName()),
                        hook.hookMethodName(),
                        MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor())
                );
            }
        }
        builder.with(inv);
    }

    private static void emitModifyVariable(CodeBuilder builder, MixinEngine.Hook hook, boolean isStatic) {
        MethodTypeDesc hookType = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        if (hookType.parameterCount() != 1) {
            return;
        }
        TypeKind tk = TypeKind.from(hookType.parameterType(0));
        builder.loadLocal(tk, hook.argOrVarIndex());
        builder.invokestatic(
                ClassDesc.ofInternalName(hook.hookOwnerInternalName()),
                hook.hookMethodName(),
                hookType
        );
        builder.storeLocal(tk, hook.argOrVarIndex());
    }

    private static void emitModifyConstant(CodeBuilder builder, ConstantInstruction ci, MixinEngine.Hook hook) {
        MethodTypeDesc hookType = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        if (hookType.parameterCount() == 1) {
            builder.with(ci);
        }
        builder.invokestatic(
                ClassDesc.ofInternalName(hook.hookOwnerInternalName()),
                hook.hookMethodName(),
                hookType
        );
    }

    private static void emitWrapWithCondition(CodeBuilder builder, InvokeInstruction inv, MixinEngine.Hook hook) {
        MethodTypeDesc targetType = inv.typeSymbol();
        int hasReceiver = inv.opcode() == Opcode.INVOKESTATIC ? 0 : 1;
        int paramCount = targetType.parameterCount();
        int totalSlots = paramCount + hasReceiver;
        int[] slots = new int[totalSlots];
        TypeKind[] kinds = new TypeKind[totalSlots];
        for (int i = paramCount - 1; i >= 0; i--) {
            kinds[hasReceiver + i] = TypeKind.from(targetType.parameterType(i));
            slots[hasReceiver + i] = builder.allocateLocal(kinds[hasReceiver + i]);
            builder.storeLocal(kinds[hasReceiver + i], slots[hasReceiver + i]);
        }
        if (hasReceiver == 1) {
            kinds[0] = TypeKind.REFERENCE;
            slots[0] = builder.allocateLocal(TypeKind.REFERENCE);
            builder.astore(slots[0]);
        }

        MethodTypeDesc condDesc = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        if (condDesc.parameterCount() == totalSlots) {
            for (int i = 0; i < totalSlots; i++) {
                builder.loadLocal(kinds[i], slots[i]);
            }
        }
        builder.invokestatic(ClassDesc.ofInternalName(hook.hookOwnerInternalName()), hook.hookMethodName(), condDesc);
        builder.ifThen(Opcode.IFNE, block -> {
            for (int i = 0; i < totalSlots; i++) {
                block.loadLocal(kinds[i], slots[i]);
            }
            block.with(inv);
        });
    }

    private static void emitWrapOperation(CodeBuilder builder, InvokeInstruction inv, MixinEngine.Hook hook) {
        MethodTypeDesc targetType = inv.typeSymbol();
        boolean isStaticCall = inv.opcode() == Opcode.INVOKESTATIC;
        int hasReceiver = isStaticCall ? 0 : 1;
        int paramCount = targetType.parameterCount();
        int total = hasReceiver + paramCount;
        int[] slots = new int[total];
        TypeKind[] kinds = new TypeKind[total];
        for (int i = paramCount - 1; i >= 0; i--) {
            kinds[hasReceiver + i] = TypeKind.from(targetType.parameterType(i));
            slots[hasReceiver + i] = builder.allocateLocal(kinds[hasReceiver + i]);
            builder.storeLocal(kinds[hasReceiver + i], slots[hasReceiver + i]);
        }
        if (hasReceiver == 1) {
            kinds[0] = TypeKind.REFERENCE;
            slots[0] = builder.allocateLocal(TypeKind.REFERENCE);
            builder.astore(slots[0]);
        }

        DirectMethodHandleDesc.Kind mhKind = switch (inv.opcode()) {
            case INVOKESTATIC -> DirectMethodHandleDesc.Kind.STATIC;
            case INVOKEINTERFACE -> DirectMethodHandleDesc.Kind.INTERFACE_VIRTUAL;
            case INVOKESPECIAL -> DirectMethodHandleDesc.Kind.SPECIAL;
            default -> DirectMethodHandleDesc.Kind.VIRTUAL;
        };
        DirectMethodHandleDesc targetHandle = MethodHandleDesc.ofMethod(
                mhKind,
                inv.owner().asSymbol(),
                inv.name().stringValue(),
                targetType
        );

        int opSlot = builder.allocateLocal(TypeKind.REFERENCE);
        int arrSlot = builder.allocateLocal(TypeKind.REFERENCE);
        builder.ldc(total);
        builder.anewarray(ClassDesc.of("java.lang.Object"));
        builder.astore(arrSlot);
        for (int i = 0; i < total; i++) {
            builder.aload(arrSlot);
            builder.ldc(i);
            loadBoxed(builder, kinds[i], slots[i]);
            builder.aastore();
        }
        builder.ldc(targetHandle);
        builder.aload(arrSlot);
        builder.invokestatic(
                ClassDesc.of(MixinTransformer.class.getName()),
                "createOperation",
                MethodTypeDesc.ofDescriptor("(Ljava/lang/invoke/MethodHandle;[Ljava/lang/Object;)Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;")
        );
        builder.astore(opSlot);

        // Now push args expected by hook method + Operation at the end
        MethodTypeDesc hookType = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        int hookArgsWithoutOp = hookType.parameterCount() - 1;
        for (int i = 0; i < hookArgsWithoutOp && i < total; i++) {
            builder.loadLocal(kinds[i], slots[i]);
        }
        builder.aload(opSlot);
        builder.invokestatic(ClassDesc.ofInternalName(hook.hookOwnerInternalName()), hook.hookMethodName(), hookType);

        if (!targetType.returnType().equals(ClassDesc.ofDescriptor("V"))
                && !hookType.returnType().equals(targetType.returnType())
                && hookType.returnType().equals(ClassDesc.of("java.lang.Object"))) {
            unboxOrCast(builder, targetType.returnType());
        }
    }

    public static Operation<Object> wrapInvokeHelper(java.lang.invoke.MethodHandle mh, Object[] bound) {
        return createOperation(mh, bound);
    }

    public static Operation<Object> createOperation(java.lang.invoke.MethodHandle mh, Object[] bound) {
        return args -> {
            try {
                Object[] effective = (args != null && args.length > 0) ? args : bound;
                return mh.invokeWithArguments(effective);
            } catch (Throwable t) {
                throw new RuntimeException(t);
            }
        };
    }

    private static void emitOverwriteBody(CodeBuilder cb, MethodModel mm, MixinEngine.Hook overwrite) {
        boolean isStatic = (mm.flags().flagsMask() & 0x0008) != 0;
        MethodTypeDesc targetType = mm.methodTypeSymbol();
        MethodTypeDesc hookType = MethodTypeDesc.ofDescriptor(overwrite.hookMethodDescriptor());
        int slot = isStatic ? 0 : 1;
        int paramIdx = 0;
        if (!isStatic && hookType.parameterCount() == targetType.parameterCount() + 1) {
            cb.aload(0);
            paramIdx = 1;
        }
        for (int i = 0; i < targetType.parameterCount() && (paramIdx + i) < hookType.parameterCount(); i++) {
            TypeKind tk = TypeKind.from(targetType.parameterType(i));
            cb.loadLocal(tk, slot);
            slot += tk.slotSize();
        }
        cb.invokestatic(
                ClassDesc.ofInternalName(overwrite.hookOwnerInternalName()),
                overwrite.hookMethodName(),
                hookType
        );
        TypeKind retKind = TypeKind.from(targetType.returnType());
        if (retKind == TypeKind.VOID) {
            cb.return_();
        } else {
            cb.return_(retKind);
        }
    }

    private static void emitAccessorBridge(ClassBuilder cb, String ownerInternal, MixinEngine.Hook hook, FieldModel targetField) {
        String accessorName = hook.hookMethodName();
        MethodTypeDesc mtd = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        boolean isSetter = mtd.returnType().equals(ClassDesc.ofDescriptor("V")) && mtd.parameterCount() == 1;
        ClassDesc fieldType = targetField != null
                ? ClassDesc.ofDescriptor(targetField.fieldType().stringValue())
                : (isSetter ? mtd.parameterType(0) : mtd.returnType());
        boolean isStaticField = targetField != null && (targetField.flags().flagsMask() & 0x0008) != 0;

        cb.withMethodBody(accessorName, mtd, 0x0001, code -> {
            if (isSetter) {
                TypeKind tk = TypeKind.from(fieldType);
                if (!isStaticField) {
                    code.aload(0);
                }
                code.loadLocal(tk, 1);
                code.fieldAccess(isStaticField ? Opcode.PUTSTATIC : Opcode.PUTFIELD,
                        ClassDesc.ofInternalName(ownerInternal), hook.atTargetName(), fieldType);
                code.return_();
            } else {
                TypeKind tk = TypeKind.from(fieldType);
                if (!isStaticField) {
                    code.aload(0);
                }
                code.fieldAccess(isStaticField ? Opcode.GETSTATIC : Opcode.GETFIELD,
                        ClassDesc.ofInternalName(ownerInternal), hook.atTargetName(), fieldType);
                code.return_(tk);
            }
        });
    }

    private static void emitInvokerBridge(ClassBuilder cb, String ownerInternal, MixinEngine.Hook hook, Map<String, MethodModel> methodsByKey) {
        MethodTypeDesc mtd = MethodTypeDesc.ofDescriptor(hook.hookMethodDescriptor());
        String key = hook.atTargetName() + hook.atTargetDescriptor();
        MethodModel targetMethod = methodsByKey.get(key);
        boolean isStaticMethod = targetMethod != null && (targetMethod.flags().flagsMask() & 0x0008) != 0;

        cb.withMethodBody(hook.hookMethodName(), mtd, 0x0001, code -> {
            int slot = 1;
            if (!isStaticMethod) {
                code.aload(0);
            }
            for (int i = 0; i < mtd.parameterCount(); i++) {
                TypeKind tk = TypeKind.from(mtd.parameterType(i));
                code.loadLocal(tk, slot);
                slot += tk.slotSize();
            }
            Opcode op = isStaticMethod ? Opcode.INVOKESTATIC : Opcode.INVOKEVIRTUAL;
            code.invoke(op, ClassDesc.ofInternalName(ownerInternal), hook.atTargetName(), mtd, false);
            TypeKind ret = TypeKind.from(mtd.returnType());
            if (ret == TypeKind.VOID) {
                code.return_();
            } else {
                code.return_(ret);
            }
        });
    }

    private static boolean matchesAtTarget(String owner, String name, String desc, MixinEngine.Hook hook) {
        if (!hook.atTargetName().isEmpty() && !hook.atTargetName().equals(name)) {
            return false;
        }
        if (!hook.atTargetOwner().isEmpty() && !hook.atTargetOwner().equals(owner)) {
            return false;
        }
        if (!hook.atTargetDescriptor().isEmpty() && !hook.atTargetDescriptor().equals(desc)) {
            return false;
        }
        return true;
    }

    private static boolean matchesConstant(ConstantDesc val, String expected) {
        if (expected == null || expected.isEmpty() || val == null) {
            return false;
        }
        if (expected.startsWith("I:") && val instanceof Integer iv) {
            return iv == Integer.parseInt(expected.substring(2));
        }
        if (expected.startsWith("J:") && val instanceof Long lv) {
            return lv == Long.parseLong(expected.substring(2));
        }
        if (expected.startsWith("F:") && val instanceof Float fv) {
            return Float.compare(fv, Float.parseFloat(expected.substring(2))) == 0;
        }
        if (expected.startsWith("D:") && val instanceof Double dv) {
            return Double.compare(dv, Double.parseDouble(expected.substring(2))) == 0;
        }
        if (expected.startsWith("S:") && val instanceof String sv) {
            return sv.equals(expected.substring(2));
        }
        return false;
    }

    private static void loadBoxed(CodeBuilder cb, TypeKind tk, int slot) {
        cb.loadLocal(tk, slot);
        switch (tk) {
            case INT, BOOLEAN, BYTE, CHAR, SHORT -> cb.invokestatic(ClassDesc.of("java.lang.Integer"), "valueOf", MethodTypeDesc.ofDescriptor("(I)Ljava/lang/Integer;"));
            case LONG -> cb.invokestatic(ClassDesc.of("java.lang.Long"), "valueOf", MethodTypeDesc.ofDescriptor("(J)Ljava/lang/Long;"));
            case FLOAT -> cb.invokestatic(ClassDesc.of("java.lang.Float"), "valueOf", MethodTypeDesc.ofDescriptor("(F)Ljava/lang/Float;"));
            case DOUBLE -> cb.invokestatic(ClassDesc.of("java.lang.Double"), "valueOf", MethodTypeDesc.ofDescriptor("(D)Ljava/lang/Double;"));
            default -> {}
        }
    }

    private static void unboxOrCast(CodeBuilder cb, ClassDesc ret) {
        switch (ret.descriptorString()) {
            case "I" -> {
                cb.checkcast(ClassDesc.of("java.lang.Number"));
                cb.invokevirtual(ClassDesc.of("java.lang.Number"), "intValue", MethodTypeDesc.ofDescriptor("()I"));
            }
            case "J" -> {
                cb.checkcast(ClassDesc.of("java.lang.Number"));
                cb.invokevirtual(ClassDesc.of("java.lang.Number"), "longValue", MethodTypeDesc.ofDescriptor("()J"));
            }
            case "D" -> {
                cb.checkcast(ClassDesc.of("java.lang.Number"));
                cb.invokevirtual(ClassDesc.of("java.lang.Number"), "doubleValue", MethodTypeDesc.ofDescriptor("()D"));
            }
            case "F" -> {
                cb.checkcast(ClassDesc.of("java.lang.Number"));
                cb.invokevirtual(ClassDesc.of("java.lang.Number"), "floatValue", MethodTypeDesc.ofDescriptor("()F"));
            }
            case "Z" -> {
                cb.checkcast(ClassDesc.of("java.lang.Boolean"));
                cb.invokevirtual(ClassDesc.of("java.lang.Boolean"), "booleanValue", MethodTypeDesc.ofDescriptor("()Z"));
            }
            default -> cb.checkcast(ret);
        }
    }
}
