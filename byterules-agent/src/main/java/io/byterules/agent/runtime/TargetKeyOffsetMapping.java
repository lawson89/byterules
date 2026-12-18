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

    @Override
    public Target resolve(
            TypeDescription instrumentedType,
            MethodDescription instrumentedMethod,
            Assigner assigner,
            Advice.ArgumentHandler argumentHandler,
            Sort sort) {
        StringBuilder sb = new StringBuilder();
        sb.append(instrumentedType.getName())
                .append('#')
                .append(instrumentedMethod.getInternalName())
                .append('(');
        ParameterList<?> parameters = instrumentedMethod.getParameters();
        for (int i = 0; i < parameters.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            ParameterDescription param = parameters.get(i);
            sb.append(param.getType().asErasure().getActualName());
        }
        sb.append(')');
        return Target.ForStackManipulation.of(sb.toString());
    }
}
