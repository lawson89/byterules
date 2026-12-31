package io.byterules.agent.runtime;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.method.ParameterDescription;
import net.bytebuddy.description.method.ParameterList;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

public final class TargetKeyOffsetMapping implements Advice.OffsetMapping {

    public static final TargetKeyOffsetMapping INSTANCE = new TargetKeyOffsetMapping();

    private TargetKeyOffsetMapping() {
    }

    static String formatParamsDescriptor(MethodDescription methodDesc) {
        ParameterList<?> parameters = methodDesc.getParameters();
        if (parameters.isEmpty()) {
            return "()";
        }
        StringBuilder sb = new StringBuilder();
        sb.append('(');
        for (int i = 0; i < parameters.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            ParameterDescription param = parameters.get(i);
            sb.append(param.getType().asErasure().getActualName());
        }
        sb.append(')');
        return sb.toString();
    }

    static String formatParamsDescriptor(Class<?>[] parameterTypes) {
        if (parameterTypes == null || parameterTypes.length == 0) {
            return "()";
        }
        StringBuilder sb = new StringBuilder();
        sb.append('(');
        for (int i = 0; i < parameterTypes.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(parameterTypes[i].getTypeName());
        }
        sb.append(')');
        return sb.toString();
    }

    @Override
    public Target resolve(
            TypeDescription instrumentedType,
            MethodDescription instrumentedMethod,
            Assigner assigner,
            Advice.ArgumentHandler argumentHandler,
            Sort sort) {
        String targetKey = instrumentedType.getName()
                + '#'
                + instrumentedMethod.getInternalName()
                + formatParamsDescriptor(instrumentedMethod);
        return Target.ForStackManipulation.of(targetKey);
    }
}