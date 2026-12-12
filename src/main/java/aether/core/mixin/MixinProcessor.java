package aether.core.mixin;

import aether.core.mapping.ClassHierarchyGraph;
import aether.core.mapping.MappingTable;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.util.ArrayList;
import java.util.List;

public final class MixinProcessor {

    public record ShadowMember(String name, String descriptor, boolean isFinal, boolean isMethod) {}

    public record ParsedMixin(
            String mixinInternalName,
            List<String> targetClassNames,
            int priority,
            List<ShadowMember> shadows,
            List<String> uniqueMembers,
            List<MixinEngine.Hook> hooks
    ) {}

    public static ParsedMixin processClassBytes(
            byte[] mixinBytes,
            RefmapTable refmap,
            MappingTable mappingTable,
            ClassHierarchyGraph hierarchy
    ) {
        ClassModel model = ClassFile.of().parse(mixinBytes);
        String mixinInternal = model.thisClass().asInternalName();

        List<String> targets = new ArrayList<>();
        int priority = 1000;

        for (Annotation ann : classAnnotations(model)) {
            String desc = ann.classSymbol().descriptorString();
            if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(desc)) {
                for (AnnotationElement el : ann.elements()) {
                    String elName = el.name().stringValue();
                    if ("value".equals(elName) && el.value() instanceof AnnotationValue.OfArray arr) {
                        for (AnnotationValue v : arr.values()) {
                            if (v instanceof AnnotationValue.OfClass cls) {
                                String targetInternal = internalFromClassDesc(cls.classSymbol().descriptorString());
                                targets.add(remapClass(targetInternal, mappingTable).replace('/', '.'));
                            }
                        }
                    } else if ("targets".equals(elName) && el.value() instanceof AnnotationValue.OfArray arr) {
                        for (AnnotationValue v : arr.values()) {
                            if (v instanceof AnnotationValue.OfString str) {
                                String targetInternal = str.stringValue().replace('.', '/');
                                targets.add(remapClass(targetInternal, mappingTable).replace('/', '.'));
                            }
                        }
                    } else if ("priority".equals(elName) && el.value() instanceof AnnotationValue.OfInt iv) {
                        priority = iv.intValue();
                    }
                }
            }
        }

        List<ShadowMember> shadows = new ArrayList<>();
        List<String> uniques = new ArrayList<>();
        List<MixinEngine.Hook> hooks = new ArrayList<>();

        for (FieldModel fm : model.fields()) {
            List<Annotation> anns = fieldAnnotations(fm);
            if (hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Shadow;")) {
                boolean isFinal = hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Final;");
                shadows.add(new ShadowMember(fm.fieldName().stringValue(), fm.fieldType().stringValue(), isFinal, false));
            }
            if (hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Unique;")) {
                uniques.add(fm.fieldName().stringValue());
            }
        }

        String primaryTargetInternal = targets.isEmpty() ? "" : targets.getFirst().replace('.', '/');

        for (MethodModel mm : model.methods()) {
            List<Annotation> anns = methodAnnotations(mm);
            String mName = mm.methodName().stringValue();
            String mDesc = mm.methodType().stringValue();
            if (hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Shadow;")) {
                boolean isFinal = hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Final;");
                shadows.add(new ShadowMember(mName, mDesc, isFinal, true));
            }
            if (hasAnnotation(anns, "Lorg/spongepowered/asm/mixin/Unique;")) {
                uniques.add(mName + mDesc);
            }

            for (Annotation ann : anns) {
                String annDesc = ann.classSymbol().descriptorString();
                for (String targetClassDot : targets) {
                    String targetInternal = targetClassDot.replace('.', '/');
                    extractHookFromAnnotation(annDesc, ann, mixinInternal, mName, mDesc, targetClassDot, targetInternal, refmap, mappingTable, hierarchy, priority, hooks);
                }
            }
        }

        return new ParsedMixin(mixinInternal, List.copyOf(targets), priority, List.copyOf(shadows), List.copyOf(uniques), List.copyOf(hooks));
    }

    private static void extractHookFromAnnotation(
            String annDesc,
            Annotation ann,
            String mixinInternal,
            String handlerName,
            String handlerDesc,
            String targetClassDot,
            String targetInternal,
            RefmapTable refmap,
            MappingTable mappingTable,
            ClassHierarchyGraph hierarchy,
            int priority,
            List<MixinEngine.Hook> out
    ) {
        switch (annDesc) {
            case "Lorg/spongepowered/asm/mixin/injection/Inject;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                boolean cancellable = booleanElement(ann, "cancellable", false);
                List<Annotation> ats = annotationArrayElement(ann, "at");
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    for (Annotation at : ats) {
                        String atValue = stringElement(at, "value", "HEAD");
                        String atTarget = stringElement(at, "target", "");
                        int ordinal = intElement(at, "ordinal", -1);
                        RefmapTable.TargetMember resolvedAt = atTarget.isEmpty()
                                ? null
                                : resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                        MixinEngine.InjectionPoint pt = parsePoint(atValue);
                        out.add(new MixinEngine.Hook(
                                targetClassDot,
                                resolvedMethod.name(),
                                resolvedMethod.descriptor(),
                                pt,
                                MixinEngine.Kind.INJECT,
                                mixinInternal,
                                handlerName,
                                handlerDesc,
                                cancellable,
                                resolvedAt != null ? resolvedAt.ownerInternalName() : "",
                                resolvedAt != null ? resolvedAt.name() : "",
                                resolvedAt != null ? resolvedAt.descriptor() : "",
                                -1,
                                ordinal,
                                "",
                                priority
                        ));
                    }
                }
            }
            case "Lorg/spongepowered/asm/mixin/injection/Redirect;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                Annotation at = annotationElement(ann, "at");
                if (at != null) {
                    String atTarget = stringElement(at, "target", "");
                    int ordinal = intElement(at, "ordinal", -1);
                    RefmapTable.TargetMember resolvedAt = resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                    for (String mRef : methods) {
                        RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.REDIRECT,
                                mixinInternal, handlerName, handlerDesc, false,
                                resolvedAt.ownerInternalName(), resolvedAt.name(), resolvedAt.descriptor(),
                                -1, ordinal, "", priority
                        ));
                    }
                }
            }
            case "Lorg/spongepowered/asm/mixin/injection/ModifyArg;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                Annotation at = annotationElement(ann, "at");
                int argIndex = intElement(ann, "index", 0);
                if (at != null) {
                    String atTarget = stringElement(at, "target", "");
                    RefmapTable.TargetMember resolvedAt = resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                    for (String mRef : methods) {
                        RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.MODIFY_ARG,
                                mixinInternal, handlerName, handlerDesc, false,
                                resolvedAt.ownerInternalName(), resolvedAt.name(), resolvedAt.descriptor(),
                                argIndex, -1, "", priority
                        ));
                    }
                }
            }
            case "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                int varIndex = intElement(ann, "index", 1);
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    out.add(new MixinEngine.Hook(
                            targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                            MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.MODIFY_VARIABLE,
                            mixinInternal, handlerName, handlerDesc, false,
                            "", "", "",
                            varIndex, -1, "", priority
                    ));
                }
            }
            case "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                List<Annotation> constants = annotationArrayElement(ann, "constant");
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    for (Annotation c : constants) {
                        String constMatch = extractConstantKey(c);
                        int ordinal = intElement(c, "ordinal", -1);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.MODIFY_CONSTANT,
                                mixinInternal, handlerName, handlerDesc, false,
                                "", "", "",
                                -1, ordinal, constMatch, priority
                        ));
                    }
                }
            }
            case "Lorg/spongepowered/asm/mixin/Overwrite;" -> {
                out.add(new MixinEngine.Hook(
                        targetClassDot, handlerName, handlerDesc,
                        MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.OVERWRITE,
                        mixinInternal, handlerName, handlerDesc, false,
                        "", "", "", -1, -1, "", priority
                ));
            }
            case "Lorg/spongepowered/asm/mixin/gen/Accessor;" -> {
                String targetField = stringElement(ann, "value", inferAccessorFieldName(handlerName));
                out.add(new MixinEngine.Hook(
                        targetClassDot, handlerName, handlerDesc,
                        MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.ACCESSOR,
                        mixinInternal, handlerName, handlerDesc, false,
                        targetInternal, targetField, "", -1, -1, "", priority
                ));
            }
            case "Lorg/spongepowered/asm/mixin/gen/Invoker;" -> {
                String targetMethod = stringElement(ann, "value", inferInvokerMethodName(handlerName));
                out.add(new MixinEngine.Hook(
                        targetClassDot, targetMethod, handlerDesc,
                        MixinEngine.InjectionPoint.HEAD, MixinEngine.Kind.INVOKER,
                        mixinInternal, handlerName, handlerDesc, false,
                        targetInternal, targetMethod, handlerDesc, -1, -1, "", priority
                ));
            }
            case "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                List<Annotation> ats = annotationArrayElement(ann, "at");
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    for (Annotation at : ats) {
                        String atTarget = stringElement(at, "target", "");
                        RefmapTable.TargetMember resolvedAt = resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.WRAP_OPERATION,
                                mixinInternal, handlerName, handlerDesc, false,
                                resolvedAt.ownerInternalName(), resolvedAt.name(), resolvedAt.descriptor(),
                                -1, -1, "", priority
                        ));
                    }
                }
            }
            case "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                List<Annotation> ats = annotationArrayElement(ann, "at");
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    for (Annotation at : ats) {
                        String atTarget = stringElement(at, "target", "");
                        RefmapTable.TargetMember resolvedAt = resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.WRAP_WITH_CONDITION,
                                mixinInternal, handlerName, handlerDesc, false,
                                resolvedAt.ownerInternalName(), resolvedAt.name(), resolvedAt.descriptor(),
                                -1, -1, "", priority
                        ));
                    }
                }
            }
            case "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;" -> {
                List<String> methods = stringArrayElement(ann, "method");
                List<Annotation> ats = annotationArrayElement(ann, "at");
                for (String mRef : methods) {
                    RefmapTable.TargetMember resolvedMethod = resolve(refmap, mixinInternal, mRef, targetInternal, mappingTable, hierarchy);
                    for (Annotation at : ats) {
                        String atTarget = stringElement(at, "target", "");
                        RefmapTable.TargetMember resolvedAt = resolve(refmap, mixinInternal, atTarget, "", mappingTable, hierarchy);
                        out.add(new MixinEngine.Hook(
                                targetClassDot, resolvedMethod.name(), resolvedMethod.descriptor(),
                                MixinEngine.InjectionPoint.INVOKE, MixinEngine.Kind.MODIFY_EXPRESSION_VALUE,
                                mixinInternal, handlerName, handlerDesc, false,
                                resolvedAt.ownerInternalName(), resolvedAt.name(), resolvedAt.descriptor(),
                                -1, -1, "", priority
                        ));
                    }
                }
            }
            default -> {}
        }
    }

    private static RefmapTable.TargetMember resolve(
            RefmapTable refmap, String mixinInternal, String ref, String defaultOwnerInternal,
            MappingTable mappingTable, ClassHierarchyGraph hierarchy
    ) {
        if (refmap != null) {
            return refmap.resolveToRuntime(mixinInternal, ref, defaultOwnerInternal, mappingTable, hierarchy);
        }
        return RefmapTable.TargetMember.parse(ref, defaultOwnerInternal);
    }

    private static MixinEngine.InjectionPoint parsePoint(String val) {
        return switch (val.toUpperCase()) {
            case "TAIL" -> MixinEngine.InjectionPoint.TAIL;
            case "RETURN" -> MixinEngine.InjectionPoint.RETURN;
            case "INVOKE" -> MixinEngine.InjectionPoint.INVOKE;
            case "FIELD" -> MixinEngine.InjectionPoint.FIELD;
            default -> MixinEngine.InjectionPoint.HEAD;
        };
    }

    private static String extractConstantKey(Annotation c) {
        for (AnnotationElement el : c.elements()) {
            String n = el.name().stringValue();
            if ("intValue".equals(n) && el.value() instanceof AnnotationValue.OfInt iv) {
                return "I:" + iv.intValue();
            }
            if ("longValue".equals(n) && el.value() instanceof AnnotationValue.OfLong lv) {
                return "J:" + lv.longValue();
            }
            if ("floatValue".equals(n) && el.value() instanceof AnnotationValue.OfFloat fv) {
                return "F:" + fv.floatValue();
            }
            if ("doubleValue".equals(n) && el.value() instanceof AnnotationValue.OfDouble dv) {
                return "D:" + dv.doubleValue();
            }
            if ("stringValue".equals(n) && el.value() instanceof AnnotationValue.OfString sv) {
                return "S:" + sv.stringValue();
            }
        }
        return "";
    }

    private static String inferAccessorFieldName(String methodName) {
        String raw = methodName;
        if (raw.startsWith("get") && raw.length() > 3) {
            raw = raw.substring(3);
        } else if (raw.startsWith("set") && raw.length() > 3) {
            raw = raw.substring(3);
        } else if (raw.startsWith("is") && raw.length() > 2) {
            raw = raw.substring(2);
        }
        return Character.toLowerCase(raw.charAt(0)) + raw.substring(1);
    }

    private static String inferInvokerMethodName(String methodName) {
        String raw = methodName;
        if ((raw.startsWith("invoke") || raw.startsWith("call")) && raw.length() > 6) {
            raw = raw.startsWith("invoke") ? raw.substring(6) : raw.substring(4);
            return Character.toLowerCase(raw.charAt(0)) + raw.substring(1);
        }
        return raw;
    }

    private static String remapClass(String internal, MappingTable table) {
        return table != null && !table.isEmpty() ? table.remapClass(internal) : internal;
    }

    private static String internalFromClassDesc(String desc) {
        return desc.startsWith("L") && desc.endsWith(";") ? desc.substring(1, desc.length() - 1) : desc;
    }

    private static List<Annotation> classAnnotations(ClassModel model) {
        return model.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .orElse(List.of());
    }

    private static List<Annotation> fieldAnnotations(FieldModel fm) {
        return fm.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .orElse(List.of());
    }

    private static List<Annotation> methodAnnotations(MethodModel mm) {
        return mm.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations())
                .map(RuntimeVisibleAnnotationsAttribute::annotations)
                .orElse(List.of());
    }

    private static boolean hasAnnotation(List<Annotation> anns, String desc) {
        for (Annotation a : anns) {
            if (desc.equals(a.classSymbol().descriptorString())) {
                return true;
            }
        }
        return false;
    }

    private static List<String> stringArrayElement(Annotation ann, String name) {
        List<String> result = new ArrayList<>();
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfArray arr) {
                for (AnnotationValue v : arr.values()) {
                    if (v instanceof AnnotationValue.OfString s) {
                        result.add(s.stringValue());
                    }
                }
            }
        }
        return result;
    }

    private static List<Annotation> annotationArrayElement(Annotation ann, String name) {
        List<Annotation> result = new ArrayList<>();
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfArray arr) {
                for (AnnotationValue v : arr.values()) {
                    if (v instanceof AnnotationValue.OfAnnotation oa) {
                        result.add(oa.annotation());
                    }
                }
            }
        }
        return result;
    }

    private static Annotation annotationElement(Annotation ann, String name) {
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfAnnotation oa) {
                return oa.annotation();
            }
        }
        return null;
    }

    private static String stringElement(Annotation ann, String name, String fallback) {
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfString s) {
                return s.stringValue();
            }
        }
        return fallback;
    }

    private static boolean booleanElement(Annotation ann, String name, boolean fallback) {
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfBoolean b) {
                return b.booleanValue();
            }
        }
        return fallback;
    }

    private static int intElement(Annotation ann, String name, int fallback) {
        for (AnnotationElement el : ann.elements()) {
            if (name.equals(el.name().stringValue()) && el.value() instanceof AnnotationValue.OfInt iv) {
                return iv.intValue();
            }
        }
        return fallback;
    }
}
