package com.devflow.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller method whose invocations belong in {@code audit_logs}
 * (blueprint section 14).
 *
 * <p>Put this on state-changing endpoints only. Auditing reads would multiply the table by
 * the size of the dashboard's traffic and bury the handful of entries anybody actually
 * wants to find - and a full audit trail nobody can search is the same as no audit trail.
 *
 * <p>Deliberately declarative and tiny: three constant strings, no expression language.
 * Everything else the entry needs - who, from where, what came back - {@link AuditAspect}
 * reads from the call itself, so the annotation cannot drift out of step with the method
 * it sits on.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Audited {

    /**
     * The verb-object constant recorded in {@code action}, e.g. {@code REPOSITORY_CONNECTED}.
     *
     * <p>Past tense even though the entry is written for failures too. The column is read
     * alongside {@code success}, and "attempted to connect" reads worse in every filter
     * than one stable action name that either succeeded or did not.
     */
    String action();

    /** The kind of thing being touched, e.g. {@code Repository}. Blank when nothing single is. */
    String entityType() default "";

    /** Human-readable summary for the log viewer. Blank leaves the column null. */
    String description() default "";
}
