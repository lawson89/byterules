package io.byterules.agent.config;

/**
 * Supported implementation source kinds for a rule definition.
 */
public enum HandlerSourceType {
    /** Java source file compiled in memory via Janino. */
    JAVA_FILE,
    /** Inline JEXL expression embedded in {@code bundle.toml}. */
    JEXL_EXPR,
    /** External {@code .jexl} script file contained within the bundle directory. */
    JEXL_SCRIPT
}
