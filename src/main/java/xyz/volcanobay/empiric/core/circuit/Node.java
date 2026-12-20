package xyz.volcanobay.empiric.core.circuit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a static method a circuit node as well as plain Java API. It goes in a class marked {@link Nodes}.
 * <ul>
 *     <li>Each parameter is an input named after the parameter, of the kind its Java type maps to in
 *     {@link CircuitKinds}. A {@link NodeRun} parameter gets the run instead, and is null when Java calls the method,
 *     so pass changes through {@link NodeTypes#later}.</li>
 *     <li>The result is an output named {@code value}, or one output per component when it is a record.</li>
 *     <li>Unless {@link #pure} is set, the node is a step in a chain: it runs when its {@code in} input pulses and then
 *     pulses {@code then}, or {@code none} when it returned null.</li>
 * </ul>
 * Port names come from the parameter names, so compile with {@code -parameters}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Node {

    /**
     * The node type id.
     */
    String value();

    /**
     * True if the method only computes its result from its inputs and changes nothing, so it has no chain ports and
     * runs whenever something reads it.
     */
    boolean pure() default false;

    /**
     * True if the method touches things only safe on the main thread, such as creating things. A circuit using it then
     * runs on the main thread instead of a worker.
     */
    boolean mainThread() default false;

    /**
     * The editor category, such as "Math" or "Things".
     */
    String category() default "";
}
