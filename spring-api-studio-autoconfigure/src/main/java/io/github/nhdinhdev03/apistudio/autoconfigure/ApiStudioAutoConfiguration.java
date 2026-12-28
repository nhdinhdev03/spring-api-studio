package io.github.nhdinhdev03.apistudio.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.profiler.SqlExplainService;
import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;
import io.github.nhdinhdev03.apistudio.profiler.StudioDataSourceProxyPostProcessor;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceTaskDecorator;
import io.github.nhdinhdev03.apistudio.web.StudioController;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Servlet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import javax.sql.DataSource;
import java.util.EnumSet;
import java.util.List;

/**
 * Spring Boot auto-configuration for Spring API Studio.
 */
@AutoConfiguration(
        after = {WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class},
        afterName = {
                "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
                "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration"
        }
)
@ConditionalOnClass({Servlet.class, DispatcherServlet.class, RequestMappingHandlerMapping.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnApiStudioEnabled
@EnableConfigurationProperties(ApiStudioProperties.class)
public class ApiStudioAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ApiStudioAutoConfiguration.class);

    @Bean(name = "apiStudioPath")
    @ConditionalOnMissingBean(name = "apiStudioPath")
    public String apiStudioPath(ApiStudioProperties properties) {
        return properties.normalizedPath();
    }

    @Bean
    @ConditionalOnMissingBean
    public StudioTraceStore studioTraceStore(ApiStudioProperties properties) {
        return new StudioTraceStore(properties.getSqlProfiler().getMaxTraces());
    }

    @Bean
    @ConditionalOnMissingBean
    public StudioTraceTaskDecorator studioTraceTaskDecorator() {
        return new StudioTraceTaskDecorator();
    }

    @Bean
    @ConditionalOnMissingBean
    public SqlOriginResolver sqlOriginResolver(ApiStudioProperties properties, ListableBeanFactory beanFactory) {
        return new SqlOriginResolver(resolveBasePackages(properties.getSqlProfiler().getBasePackages(), beanFactory));
    }

    @Bean
    @ConditionalOnMissingBean
    public SqlExplainService sqlExplainService(
            ApiStudioProperties properties,
            StudioTraceStore traceStore,
            ListableBeanFactory beanFactory
    ) {
        ApiStudioProperties.SqlProfiler.Explain explain = properties.getSqlProfiler().getExplain();
        DataSource dataSource = explain.isEnabled() ? resolveExplainDataSource(beanFactory) : null;
        return new SqlExplainService(
                dataSource,
                traceStore,
                explain.isEnabled(),
                explain.isAnalyze(),
                explain.getTimeoutSeconds()
        );
    }

    @Bean
    @ConditionalOnMissingBean(name = "studioTraceFilterRegistration")
    public FilterRegistrationBean<StudioTraceFilter> studioTraceFilterRegistration(
            ApiStudioProperties properties,
            StudioTraceStore traceStore
    ) {
        FilterRegistrationBean<StudioTraceFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new StudioTraceFilter(properties, traceStore));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        registration.addUrlPatterns("/*");
        registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC));
        registration.setAsyncSupported(true);
        registration.setName("springApiStudioTraceFilter");
        return registration;
    }

    @Bean
    @ConditionalOnMissingBean
    public StudioEndpointIntrospector studioEndpointIntrospector(
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> primaryMapping,
            ObjectProvider<RequestMappingHandlerMapping> fallbackMapping,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        RequestMappingHandlerMapping mapping = resolveHandlerMapping(primaryMapping, fallbackMapping);
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(ObjectMapper::new);
        return new StudioEndpointIntrospector(mapping, mapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public StudioController studioController(
            ApiStudioProperties properties,
            StudioEndpointIntrospector introspector,
            StudioTraceStore traceStore,
            Environment environment,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ListableBeanFactory beanFactory,
            ObjectProvider<StudioScenario> scenarioProvider,
            ObjectProvider<SqlExplainService> explainServiceProvider
    ) {
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(ObjectMapper::new);
        boolean hasDataSource = beanFactory.getBeanNamesForType(DataSource.class, false, false).length > 0;
        List<StudioScenario> scenarios = scenarioProvider.orderedStream().toList();
        return new StudioController(
                properties,
                introspector,
                traceStore,
                environment,
                mapper,
                hasDataSource,
                scenarios,
                explainServiceProvider.getIfAvailable()
        );
    }

    @Bean
    @ConditionalOnMissingBean(name = "studioRouteRegistrar")
    public SmartInitializingSingleton studioRouteRegistrar(
            StudioController controller,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> primaryMapping,
            ObjectProvider<RequestMappingHandlerMapping> fallbackMapping
    ) {
        return () -> {
            RequestMappingHandlerMapping mapping = resolveHandlerMapping(primaryMapping, fallbackMapping);
            if (mapping != null) {
                controller.registerRoutes(mapping);
            }
        };
    }

    private static RequestMappingHandlerMapping resolveHandlerMapping(
            ObjectProvider<RequestMappingHandlerMapping> primaryMapping,
            ObjectProvider<RequestMappingHandlerMapping> fallbackMapping
    ) {
        RequestMappingHandlerMapping mapping = primaryMapping.getIfAvailable(fallbackMapping::getIfUnique);
        if (mapping == null) {
            mapping = fallbackMapping.orderedStream().findFirst().orElse(null);
        }
        return mapping;
    }

    private static List<String> resolveBasePackages(List<String> configured, BeanFactory beanFactory) {
        if (configured != null) {
            List<String> cleaned = configured.stream()
                    .filter(p -> p != null && !p.isBlank())
                    .map(String::trim)
                    .toList();
            if (!cleaned.isEmpty()) {
                return cleaned;
            }
        }
        if (beanFactory != null && AutoConfigurationPackages.has(beanFactory)) {
            return List.copyOf(AutoConfigurationPackages.get(beanFactory));
        }
        return List.of();
    }

    private static DataSource resolveExplainDataSource(ListableBeanFactory beanFactory) {
        String[] names = beanFactory.getBeanNamesForType(DataSource.class, false, false);
        if (names.length == 0) {
            return null;
        }
        if (names.length == 1) {
            return beanFactory.getBean(names[0], DataSource.class);
        }
        try {
            return beanFactory.getBean(DataSource.class);
        } catch (NoUniqueBeanDefinitionException ex) {
            log.warn(
                    "Multiple DataSource beans found without @Primary ({}); SqlExplainService has no bound DataSource "
                            + "to avoid running EXPLAIN against the wrong database.",
                    String.join(", ", names)
            );
            return null;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(DataSource.class)
    @ConditionalOnProperty(
            prefix = "spring.api-studio.sql-profiler",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true
    )
    static class SqlProfilerConfiguration {

        @Bean
        @ConditionalOnMissingBean
        static StudioDataSourceProxyPostProcessor studioDataSourceProxyPostProcessor(
                Environment environment,
                BeanFactory beanFactory
        ) {
            ApiStudioProperties.SqlProfiler sqlProfiler = Binder.get(environment)
                    .bind("spring.api-studio.sql-profiler", ApiStudioProperties.SqlProfiler.class)
                    .orElseGet(ApiStudioProperties.SqlProfiler::new);
            List<String> basePackages = resolveBasePackages(sqlProfiler.getBasePackages(), beanFactory);
            SqlOriginResolver originResolver = new SqlOriginResolver(basePackages);
            return new StudioDataSourceProxyPostProcessor(
                    sqlProfiler.isCaptureParameters(),
                    sqlProfiler.isMaskSensitiveParameters(),
                    sqlProfiler.isCaptureStackTrace(),
                    sqlProfiler.isTrackRowCount(),
                    originResolver
            );
        }
    }
}
