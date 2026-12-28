package io.github.nhdinhdev03.apistudio.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.profiler.StudioDataSourceProxyPostProcessor;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import io.github.nhdinhdev03.apistudio.web.StudioController;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import javax.sql.DataSource;

/**
 * Spring Boot auto-configuration for Spring API Studio.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "spring.api-studio", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(ApiStudioProperties.class)
public class ApiStudioAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public StudioTraceStore studioTraceStore(ApiStudioProperties properties) {
        return new StudioTraceStore(properties.getSqlProfiler().getMaxTraces());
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
        RequestMappingHandlerMapping mapping = primaryMapping.getIfAvailable(fallbackMapping::getIfUnique);
        if (mapping == null) {
            mapping = fallbackMapping.orderedStream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("No RequestMappingHandlerMapping bean available"));
        }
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
            ObjectProvider<DataSource> dataSourceProvider
    ) {
        ObjectMapper mapper = objectMapperProvider.getIfAvailable(ObjectMapper::new);
        boolean hasDataSource = dataSourceProvider.getIfAvailable() != null;
        return new StudioController(properties, introspector, traceStore, environment, mapper, hasDataSource);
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
        static StudioDataSourceProxyPostProcessor studioDataSourceProxyPostProcessor() {
            return new StudioDataSourceProxyPostProcessor();
        }
    }
}
