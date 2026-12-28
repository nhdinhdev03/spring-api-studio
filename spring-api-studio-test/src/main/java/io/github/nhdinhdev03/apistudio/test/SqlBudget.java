package io.github.nhdinhdev03.apistudio.test;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a composite SQL regression budget enforced by {@link SqlProfilerExtension}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SqlProfilerExtension.class)
public @interface SqlBudget {

    /**
     * Maximum total SQL statements allowed, or {@code -1} to disable this check.
     */
    int maxQueries() default -1;

    /**
     * Maximum {@code SELECT} statements allowed, or {@code -1} to disable this check.
     */
    int maxSelects() default -1;

    /**
     * Maximum cumulative SQL execution time in milliseconds, or {@code -1} to disable this check.
     */
    long maxSqlTimeMs() default -1;

    /**
     * Whether N+1 SELECT patterns are permitted. Defaults to {@code false}.
     */
    boolean allowNPlusOne() default false;

    /**
     * Threshold used when {@link #allowNPlusOne()} is {@code false}.
     */
    int nPlusOneThreshold() default 3;

    /**
     * Whether exact duplicate SELECT queries are permitted. Defaults to {@code true}.
     */
    boolean allowDuplicates() default true;

    /**
     * Threshold used when {@link #allowDuplicates()} is {@code false}.
     */
    int duplicateThreshold() default 2;

    /**
     * Whether OSIV lazy-loaded queries during view/JSON serialization are permitted. Defaults to {@code true}.
     */
    boolean allowOsiv() default true;
}
