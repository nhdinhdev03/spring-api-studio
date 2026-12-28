package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.springframework.context.annotation.Conditional;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@link Conditional @Conditional} annotation that matches only when Spring API Studio is enabled
 * via {@code spring.api-studio.enabled} (default {@code true}) and no active Spring profile matches
 * {@code spring.api-studio.blocked-profiles} unless {@code spring.api-studio.allow-in-production=true}.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnApiStudioEnabledCondition.class)
public @interface ConditionalOnApiStudioEnabled {
}
