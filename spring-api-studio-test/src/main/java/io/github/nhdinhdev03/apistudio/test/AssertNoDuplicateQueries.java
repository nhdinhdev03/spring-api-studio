package io.github.nhdinhdev03.apistudio.test;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Fails the annotated JUnit 5 test (or test class) if identical SELECT queries execute repeatedly.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SqlProfilerExtension.class)
public @interface AssertNoDuplicateQueries {

    /**
     * Minimum number of executions of an identical rendered SELECT query to flag as a duplicate.
     */
    int threshold() default 2;
}
