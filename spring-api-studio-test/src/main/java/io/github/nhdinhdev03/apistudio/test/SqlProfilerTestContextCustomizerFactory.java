package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;
import io.github.nhdinhdev03.apistudio.profiler.StudioDataSourceProxyPostProcessor;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Registers SQL DataSource proxying infrastructure automatically for Spring test slices
 * (such as {@code @DataJpaTest} or {@code @JdbcTest}) whose test class or methods carry
 * any SQL regression annotation.
 *
 * <p>A low-precedence {@link BeanDefinitionRegistryPostProcessor} bean definition is used so that
 * {@code ConfigurationClassPostProcessor} runs first; if auto-configuration already registered a
 * {@link StudioDataSourceProxyPostProcessor}, that configured bean is preserved untouched.
 */
public class SqlProfilerTestContextCustomizerFactory implements ContextCustomizerFactory {

    private static final List<Class<? extends Annotation>> SQL_ANNOTATIONS = List.of(
            AssertNoNPlusOne.class,
            MaxSqlQueries.class,
            AssertNoDuplicateQueries.class,
            AssertNoOsiv.class,
            SqlBudget.class
    );

    private static final ContextCustomizer INSTANCE = new SqlProfilerContextCustomizer();

    public SqlProfilerTestContextCustomizerFactory() {
    }

    @Override
    public ContextCustomizer createContextCustomizer(
            Class<?> testClass,
            List<ContextConfigurationAttributes> configAttributes
    ) {
        return hasAnySqlAnnotation(testClass) ? INSTANCE : null;
    }

    private static boolean hasAnySqlAnnotation(Class<?> testClass) {
        Class<?> enclosing = testClass;
        while (enclosing != null && enclosing != Object.class) {
            Class<?> current = enclosing;
            while (current != null && current != Object.class) {
                for (Class<? extends Annotation> annotation : SQL_ANNOTATIONS) {
                    if (AnnotatedElementUtils.hasAnnotation(current, annotation)) {
                        return true;
                    }
                }
                for (Method method : current.getDeclaredMethods()) {
                    for (Class<? extends Annotation> annotation : SQL_ANNOTATIONS) {
                        if (AnnotatedElementUtils.hasAnnotation(method, annotation)) {
                            return true;
                        }
                    }
                }
                current = current.getSuperclass();
            }
            if (!Modifier.isStatic(enclosing.getModifiers())) {
                enclosing = enclosing.getEnclosingClass();
            } else {
                break;
            }
        }
        return false;
    }

    private static final class SqlProfilerContextCustomizer implements ContextCustomizer {

        private static final String REGISTRAR_BEAN_NAME =
                SqlProfilerFallbackRegistrar.class.getName();

        @Override
        public void customizeContext(
                ConfigurableApplicationContext context,
                MergedContextConfiguration mergedConfig
        ) {
            if (context.getBeanFactory() instanceof BeanDefinitionRegistry registry
                    && !registry.containsBeanDefinition(REGISTRAR_BEAN_NAME)) {
                RootBeanDefinition registrar = new RootBeanDefinition(SqlProfilerFallbackRegistrar.class);
                registrar.setRole(BeanDefinition.ROLE_INFRASTRUCTURE);
                registry.registerBeanDefinition(REGISTRAR_BEAN_NAME, registrar);
            }
        }

        @Override
        public boolean equals(Object other) {
            return other != null && getClass() == other.getClass();
        }

        @Override
        public int hashCode() {
            return getClass().hashCode();
        }
    }

    /**
     * Runs after {@code ConfigurationClassPostProcessor} so auto-configured profiler beans take
     * precedence when present, and registers fallback beans only in slice/minimal contexts.
     */
    public static final class SqlProfilerFallbackRegistrar
            implements BeanDefinitionRegistryPostProcessor, Ordered {

        private static final String ORIGIN_BEAN_NAME = "studioSqlOriginResolver";
        private static final String POST_PROCESSOR_BEAN_NAME = "studioDataSourceProxyPostProcessor";

        public SqlProfilerFallbackRegistrar() {
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }

        @Override
        public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) throws BeansException {
            if (hasBeanOfType(registry, StudioDataSourceProxyPostProcessor.class)
                    || registry.containsBeanDefinition(POST_PROCESSOR_BEAN_NAME)) {
                return;
            }

            String originBeanRef = null;
            if (registry instanceof ListableBeanFactory listable) {
                String[] existingOrigins = listable.getBeanNamesForType(SqlOriginResolver.class, true, false);
                if (existingOrigins.length == 1) {
                    originBeanRef = existingOrigins[0];
                } else if (existingOrigins.length == 0 && !registry.containsBeanDefinition(ORIGIN_BEAN_NAME)) {
                    RootBeanDefinition originDef = new RootBeanDefinition(SqlOriginResolver.class);
                    originDef.setRole(BeanDefinition.ROLE_INFRASTRUCTURE);
                    registry.registerBeanDefinition(ORIGIN_BEAN_NAME, originDef);
                    originBeanRef = ORIGIN_BEAN_NAME;
                }
            } else if (!registry.containsBeanDefinition(ORIGIN_BEAN_NAME)) {
                RootBeanDefinition originDef = new RootBeanDefinition(SqlOriginResolver.class);
                originDef.setRole(BeanDefinition.ROLE_INFRASTRUCTURE);
                registry.registerBeanDefinition(ORIGIN_BEAN_NAME, originDef);
                originBeanRef = ORIGIN_BEAN_NAME;
            }

            BeanDefinitionBuilder builder = BeanDefinitionBuilder
                    .rootBeanDefinition(StudioDataSourceProxyPostProcessor.class)
                    .setRole(BeanDefinition.ROLE_INFRASTRUCTURE);
            if (originBeanRef != null) {
                builder.addConstructorArgValue(true)
                        .addConstructorArgValue(true)
                        .addConstructorArgValue(true)
                        .addConstructorArgValue(true)
                        .addConstructorArgReference(originBeanRef);
            }
            registry.registerBeanDefinition(POST_PROCESSOR_BEAN_NAME, builder.getBeanDefinition());
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
            // Bean registration completes in postProcessBeanDefinitionRegistry.
        }

        private static boolean hasBeanOfType(BeanDefinitionRegistry registry, Class<?> type) {
            return registry instanceof ListableBeanFactory listable
                    && listable.getBeanNamesForType(type, true, false).length > 0;
        }
    }
}
