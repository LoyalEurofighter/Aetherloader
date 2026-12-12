package aether.core.mapping;

import java.lang.classfile.Annotation;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Interfaces;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.Superclass;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class BytecodeRemapper {

    private final MappingTable mappings;
    private final ClassHierarchyGraph hierarchy;
    private final ConcurrentHashMap<String, byte[]> cache = new ConcurrentHashMap<>();
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong remappedCount = new AtomicLong();

    public BytecodeRemapper(MappingTable mappings) {
        this(mappings, new ClassHierarchyGraph());
    }

    public BytecodeRemapper(MappingTable mappings, ClassHierarchyGraph hierarchy) {
        this.mappings = mappings;
        this.hierarchy = hierarchy != null ? hierarchy : new ClassHierarchyGraph();
    }

    public ClassHierarchyGraph hierarchy() {
        return hierarchy;
    }

    public byte[] remapClassBytes(String className, byte[] rawBytes) {
        if (mappings.isEmpty()) {
            return rawBytes;
        }
        byte[] cached = cache.get(className);
        if (cached != null) {
            cacheHits.incrementAndGet();
            return cached;
        }

        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(rawBytes);
        String thisInternal = model.thisClass().asInternalName();
        hierarchy.indexClassBytes(rawBytes);

        CodeTransform codeTransform = (builder, element) -> {
            switch (element) {
                case InvokeInstruction inv -> {
                    String oldOwner = inv.owner().asInternalName();
                    String newOwner = mappings.remapClass(oldOwner);
                    String oldDesc = inv.type().stringValue();
                    String newName = hierarchy.remapMethodInherited(mappings, oldOwner, inv.name().stringValue(), oldDesc);
                    String newDesc = mappings.remapDescriptor(oldDesc);
                    builder.invoke(
                            inv.opcode(),
                            ClassDesc.ofInternalName(newOwner),
                            newName,
                            MethodTypeDesc.ofDescriptor(newDesc),
                            inv.isInterface()
                    );
                }
                case FieldInstruction fld -> {
                    String oldOwner = fld.owner().asInternalName();
                    String newOwner = mappings.remapClass(oldOwner);
                    String oldDesc = fld.type().stringValue();
                    String newName = hierarchy.remapFieldInherited(mappings, oldOwner, fld.name().stringValue(), oldDesc);
                    String newDesc = mappings.remapDescriptor(oldDesc);
                    builder.fieldAccess(
                            fld.opcode(),
                            ClassDesc.ofInternalName(newOwner),
                            newName,
                            ClassDesc.ofDescriptor(newDesc)
                    );
                }
                case InvokeDynamicInstruction indy -> {
                    DynamicCallSiteDesc remappedIndy = remapInvokeDynamic(indy);
                    builder.invokedynamic(remappedIndy);
                }
                case NewObjectInstruction newObj -> {
                    String newType = mappings.remapClass(newObj.className().asInternalName());
                    builder.new_(ClassDesc.ofInternalName(newType));
                }
                case TypeCheckInstruction tc -> {
                    String newType = mappings.remapClass(tc.type().asInternalName());
                    if (tc.opcode() == Opcode.CHECKCAST) {
                        builder.checkcast(ClassDesc.ofInternalName(newType));
                    } else {
                        builder.instanceOf(ClassDesc.ofInternalName(newType));
                    }
                }
                case NewReferenceArrayInstruction arr -> {
                    String newType = mappings.remapClass(arr.componentType().asInternalName());
                    builder.anewarray(ClassDesc.ofInternalName(newType));
                }
                default -> builder.with(element);
            }
        };

        ClassTransform classTransform = (classBuilder, classElement) -> {
            switch (classElement) {
                case Superclass sc -> {
                    String newSuper = mappings.remapClass(sc.superclassEntry().asInternalName());
                    classBuilder.withSuperclass(ClassDesc.ofInternalName(newSuper));
                }
                case Interfaces ifaces -> {
                    List<ClassDesc> mappedIfaces = ifaces.interfaces().stream()
                            .map(ClassEntry::asInternalName)
                            .map(mappings::remapClass)
                            .map(ClassDesc::ofInternalName)
                            .toList();
                    classBuilder.withInterfaceSymbols(mappedIfaces);
                }
                case FieldModel fm -> {
                    String oldDesc = fm.fieldType().stringValue();
                    String mappedName = hierarchy.remapFieldInherited(mappings, thisInternal, fm.fieldName().stringValue(), oldDesc);
                    String mappedDesc = mappings.remapDescriptor(oldDesc);
                    classBuilder.withField(mappedName, ClassDesc.ofDescriptor(mappedDesc), fb -> {
                        for (var fe : fm.elementList()) {
                            if (fe instanceof RuntimeVisibleAnnotationsAttribute rvaa) {
                                fb.with(remapAnnotations(rvaa));
                            } else {
                                fb.with(fe);
                            }
                        }
                    });
                }
                case MethodModel mm -> {
                    String mName = mm.methodName().stringValue();
                    String oldDesc = mm.methodType().stringValue();
                    String mappedName = (mName.equals("<init>") || mName.equals("<clinit>"))
                            ? mName
                            : hierarchy.remapMethodInherited(mappings, thisInternal, mName, oldDesc);
                    String mappedDesc = mappings.remapDescriptor(oldDesc);
                    classBuilder.withMethod(mappedName, MethodTypeDesc.ofDescriptor(mappedDesc), mm.flags().flagsMask(), mb -> {
                        for (var me : mm.elementList()) {
                            if (me instanceof RuntimeVisibleAnnotationsAttribute rvaa) {
                                mb.with(remapAnnotations(rvaa));
                            } else if (me instanceof java.lang.classfile.CodeModel cm) {
                                mb.transformCode(cm, codeTransform);
                            } else {
                                mb.with(me);
                            }
                        }
                    });
                }
                case RuntimeVisibleAnnotationsAttribute rvaa -> classBuilder.with(remapAnnotations(rvaa));
                default -> classBuilder.with(classElement);
            }
        };

        byte[] transformed = cf.transformClass(model, classTransform);
        cache.put(className, transformed);
        remappedCount.incrementAndGet();
        return transformed;
    }

    private DynamicCallSiteDesc remapInvokeDynamic(InvokeDynamicInstruction indy) {
        DirectMethodHandleDesc bsm = remapMethodHandle(indy.bootstrapMethod());
        String oldDesc = indy.typeSymbol().descriptorString();
        String invName = indy.name().stringValue();
        String newInvName = invName;
        MethodTypeDesc newInvType = MethodTypeDesc.ofDescriptor(mappings.remapDescriptor(oldDesc));

        ConstantDesc[] origArgs = indy.bootstrapArgs().toArray(ConstantDesc[]::new);
        ConstantDesc[] mappedArgs = new ConstantDesc[origArgs.length];
        for (int i = 0; i < origArgs.length; i++) {
            mappedArgs[i] = remapConstantDesc(origArgs[i]);
        }

        if ("java/lang/invoke/LambdaMetafactory".equals(bsm.owner().descriptorString().replace("L", "").replace(";", ""))
                || bsm.owner().displayName().equals("LambdaMetafactory")) {
            ClassDesc iface = newInvType.returnType();
            if (iface.isClassOrInterface()) {
                String ifaceInternal = internalNameFromDesc(iface.descriptorString());
                if (origArgs.length >= 1 && origArgs[0] instanceof MethodTypeDesc samType) {
                    newInvName = hierarchy.remapMethodInherited(mappings, ifaceInternal, invName, samType.descriptorString());
                }
            }
        }

        return DynamicCallSiteDesc.of(bsm, newInvName, newInvType, mappedArgs);
    }

    private ConstantDesc remapConstantDesc(ConstantDesc desc) {
        if (desc instanceof MethodTypeDesc mtd) {
            return MethodTypeDesc.ofDescriptor(mappings.remapDescriptor(mtd.descriptorString()));
        }
        if (desc instanceof DirectMethodHandleDesc dmhd) {
            return remapMethodHandle(dmhd);
        }
        if (desc instanceof ClassDesc cd && cd.isClassOrInterface()) {
            String internal = internalNameFromDesc(cd.descriptorString());
            return ClassDesc.ofInternalName(mappings.remapClass(internal));
        }
        return desc;
    }

    private DirectMethodHandleDesc remapMethodHandle(DirectMethodHandleDesc handle) {
        String ownerInternal = internalNameFromDesc(handle.owner().descriptorString());
        String mappedOwner = mappings.remapClass(ownerInternal);
        String oldDesc = handle.lookupDescriptor();
        String mappedDesc = mappings.remapDescriptor(oldDesc);
        String mappedName = switch (handle.kind()) {
            case GETTER, SETTER, STATIC_GETTER, STATIC_SETTER ->
                    hierarchy.remapFieldInherited(mappings, ownerInternal, handle.methodName(), oldDesc);
            default -> hierarchy.remapMethodInherited(mappings, ownerInternal, handle.methodName(), oldDesc);
        };
        return MethodHandleDesc.ofMethod(
                handle.kind(),
                ClassDesc.ofInternalName(mappedOwner),
                mappedName,
                MethodTypeDesc.ofDescriptor(mappedDesc)
        );
    }

    private RuntimeVisibleAnnotationsAttribute remapAnnotations(RuntimeVisibleAnnotationsAttribute attr) {
        List<Annotation> mapped = attr.annotations().stream()
                .map(ann -> {
                    String internal = internalNameFromDesc(ann.classSymbol().descriptorString());
                    String mappedInternal = mappings.remapClass(internal);
                    return Annotation.of(ClassDesc.ofInternalName(mappedInternal), ann.elements());
                })
                .toList();
        return RuntimeVisibleAnnotationsAttribute.of(mapped);
    }

    private static String internalNameFromDesc(String descriptor) {
        if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
            return descriptor.substring(1, descriptor.length() - 1);
        }
        return descriptor;
    }

    public long remappedCount() {
        return remappedCount.get();
    }

    public long cacheHits() {
        return cacheHits.get();
    }
}
