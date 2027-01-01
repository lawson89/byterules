package io.byterules.agent.runtime;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marker parameter annotation bound by Byte Buddy offset mapping to inject the precomputed
 * canonical target key ({@code className#methodName(paramTypes)}) into advice callbacks.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface TargetKey {
}
