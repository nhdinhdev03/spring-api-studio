package io.github.nhdinhdev03.apistudio.test;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Fails the annotated JUnit 5 test (or test class) if an N+1 SELECT pattern is detected.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SqlProfilerExtension.class)
public @interface AssertNoNPlusOne {

    /**
     * Minimum number of executions of the same normalized SELECT with distinct parameters to flag as N+1.
     */
    int threshold() default 3;
}
