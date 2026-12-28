package io.github.nhdinhdev03.apistudio.test;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Fails the annotated JUnit 5 test (or test class) if any SQL query is triggered by OSIV lazy-loading
 * during view or JSON serialization.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SqlProfilerExtension.class)
public @interface AssertNoOsiv {
}
