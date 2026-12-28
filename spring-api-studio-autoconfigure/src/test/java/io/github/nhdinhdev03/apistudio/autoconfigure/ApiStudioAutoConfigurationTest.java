package io.github.nhdinhdev03.apistudio.autoconfigure;

import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.profiler.SqlExplainService;
import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;
import io.github.nhdinhdev03.apistudio.profiler.StudioDataSourceProxyPostProcessor;
import io.github.nhdinhdev03.apistudio.profiler.StudioProxyMarker;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceTaskDecorator;
import io.github.nhdinhdev03.apistudio.web.StudioController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class ApiStudioAutoConfigurationTest {

    private final WebApplicationContextRunner servletRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ApiStudioAutoConfiguration.class));

    @Test
    void registersAllCoreBeansByDefaultEvenWithoutDataSource() {
        servletRunner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasBean("apiStudioPath");
            assertThat(ctx).hasSingleBean(StudioTraceStore.class);
            assertThat(ctx).hasSingleBean(StudioTraceTaskDecorator.class);
            assertThat(ctx).hasSingleBean(SqlOriginResolver.class);
            assertThat(ctx).hasSingleBean(SqlExplainService.class);
            assertThat(ctx).hasBean("studioTraceFilterRegistration");
            assertThat(ctx).hasSingleBean(StudioEndpointIntrospector.class);
            assertThat(ctx).hasSingleBean(StudioController.class);
            assertThat(ctx).hasBean("studioRouteRegistrar");
            assertThat(ctx).hasSingleBean(StudioDataSourceProxyPostProcessor.class);
            assertThat(ctx.getBean(SqlExplainService.class).isEnabled()).isFalse();
        });
    }

    @Test
    void backsOffCompletelyWhenDisabled() {
        servletRunner
                .withPropertyValues("spring.api-studio.enabled=false")
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(StudioController.class);
                    assertThat(ctx).doesNotHaveBean(StudioTraceStore.class);
                    assertThat(ctx).doesNotHaveBean(SqlExplainService.class);
                    assertThat(ctx).doesNotHaveBean(StudioEndpointIntrospector.class);
                    assertThat(ctx).doesNotHaveBean(StudioDataSourceProxyPostProcessor.class);
                    assertThat(ctx).doesNotHaveBean("studioTraceFilterRegistration");
                    assertThat(ctx).doesNotHaveBean("studioRouteRegistrar");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "prd", "prod-us"})
    void blocksActivationInProductionProfilesByDefault(String profile) {
        servletRunner
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles(profile))
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(StudioController.class);
                    assertThat(ctx).doesNotHaveBean(StudioDataSourceProxyPostProcessor.class);
                });
    }

    @Test
    void allowsActivationInProductionWhenExplicitlyOverridden() {
        servletRunner
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod-us"))
                .withPropertyValues("spring.api-studio.allow-in-production=true")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(StudioController.class);
                });
    }

    @Test
    void handlesMultipleDataSourcesWithoutPrimaryAndDisablesExplainSafely() {
        servletRunner
                .withUserConfiguration(MultiDataSourceConfig.class)
                .withPropertyValues("spring.api-studio.sql-profiler.explain.enabled=true")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).hasSingleBean(SqlExplainService.class);
                    assertThat(ctx.getBean("primaryCandidate", DataSource.class)).isInstanceOf(StudioProxyMarker.class);
                    assertThat(ctx.getBean("secondaryCandidate", DataSource.class)).isInstanceOf(StudioProxyMarker.class);
                });
    }

    @Test
    void respectsSqlProfilerDisabledAndExplainEnabledToggle() {
        servletRunner
                .withUserConfiguration(SingleDataSourceConfig.class)
                .withPropertyValues(
                        "spring.api-studio.sql-profiler.enabled=false",
                        "spring.api-studio.sql-profiler.explain.enabled=true"
                )
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(StudioDataSourceProxyPostProcessor.class);
                    assertThat(ctx.getBean(DataSource.class)).isNotInstanceOf(StudioProxyMarker.class);
                    assertThat(ctx.getBean(SqlExplainService.class).isEnabled()).isTrue();
                });
    }

    @Test
    void honorsCustomBeanOverrides() {
        servletRunner
                .withUserConfiguration(CustomOverridesConfig.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(StudioTraceStore.class))
                            .isSameAs(ctx.getBean(CustomOverridesConfig.class).customStore);
                    assertThat(ctx.getBean("apiStudioPath", String.class)).isEqualTo("/override-path");
                });
    }

    @Test
    void backsOffInNonServletAndReactiveContexts() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ApiStudioAutoConfiguration.class))
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(StudioController.class);
                });

        new ReactiveWebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ApiStudioAutoConfiguration.class))
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx).doesNotHaveBean(StudioController.class);
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class SingleDataSourceConfig {
        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:single_ac;DB_CLOSE_DELAY=-1", "sa", "");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class MultiDataSourceConfig {
        @Bean
        DataSource primaryCandidate() {
            return new DriverManagerDataSource("jdbc:h2:mem:multi_a;DB_CLOSE_DELAY=-1", "sa", "");
        }

        @Bean
        DataSource secondaryCandidate() {
            return new DriverManagerDataSource("jdbc:h2:mem:multi_b;DB_CLOSE_DELAY=-1", "sa", "");
        }
    }

    @Configuration
    static class CustomOverridesConfig {
        final StudioTraceStore customStore = new StudioTraceStore(25);

        @Bean
        StudioTraceStore customTraceStore() {
            return customStore;
        }

        @Bean(name = "apiStudioPath")
        String apiStudioPath() {
            return "/override-path";
        }
    }
}
