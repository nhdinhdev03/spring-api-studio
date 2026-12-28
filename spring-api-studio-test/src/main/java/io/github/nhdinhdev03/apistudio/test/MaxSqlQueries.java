package io.github.nhdinhdev03.apistudio.test;

import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Fails the annotated JUnit 5 test (or test class) if executed SQL queries exceed {@link #value()}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SqlProfilerExtension.class)
public @interface MaxSqlQueries {

    /**
     * Maximum permitted number of SQL statements (or SELECT statements when {@link #selectOnly()} is {@code true}).
     */
    int value();

    /**
     * When {@code true}, only {@code SELECT} statements are counted against {@link #value()}.
     */
    boolean selectOnly() default false;
}
