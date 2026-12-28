package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;

import static io.github.nhdinhdev03.apistudio.test.StudioMockMvcResultMatchers.sqlTrace;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StudioMockMvcResultMatchersTest {

    @RestController
    static class SampleController {
        @GetMapping("/clean")
        public String clean() {
            StudioTraceContextHolder.recordSql("SELECT id FROM items WHERE id = 1", 1_000_000L);
            return "ok";
        }

        @GetMapping("/n1")
        public String nPlusOne() {
            for (int i = 1; i <= 3; i++) {
                StudioTraceContextHolder.recordSql("SELECT name FROM items WHERE id = " + i, 500_000L);
            }
            return "n1";
        }

        @GetMapping("/dup")
        public String duplicate() {
            StudioTraceContextHolder.recordSql("SELECT name FROM items WHERE id = 1", 500_000L);
            StudioTraceContextHolder.recordSql("SELECT name FROM items WHERE id = 1", 500_000L);
            return "dup";
        }

        @GetMapping("/osiv")
        public String osiv() {
            StudioTraceContextHolder.get().recordSql(
                    "SELECT * FROM profiles WHERE user_id = 1", 500_000L, Map.of(), 0, true, 1L,
                    "ProfileDto.java:9", List.of(), true, false, null
            );
            return "osiv";
        }
    }

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    private MockMvc buildWithFilter() {
        StudioTraceStore store = new StudioTraceStore(20);
        ApiStudioProperties props = new ApiStudioProperties();

        GenericWebApplicationContext wac = new GenericWebApplicationContext(new MockServletContext());
        wac.getBeanFactory().registerSingleton("studioTraceStore", store);
        wac.getServletContext().setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, wac);

        wac.getBeanFactory().registerSingleton("sampleController", new SampleController());
        wac.refresh();

        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(wac);
        mapping.afterPropertiesSet();

        RequestMappingHandlerAdapter adapter = new RequestMappingHandlerAdapter();
        adapter.setApplicationContext(wac);
        adapter.afterPropertiesSet();

        wac.getBeanFactory().registerSingleton("handlerMapping", mapping);
        wac.getBeanFactory().registerSingleton("handlerAdapter", adapter);

        return MockMvcBuilders.webAppContextSetup(wac)
                .addFilters(new StudioTraceFilter(props, store))
                .build();
    }

    @Test
    void matchesAllSqlTraceAssertionsViaStudioTraceFilterAndStoreLookup() throws Exception {
        MockMvc mvc = buildWithFilter();

        mvc.perform(get("/clean").header(StudioTraceFilter.HEADER_TRACE, "mvc-clean"))
                .andExpect(status().isOk())
                .andExpect(sqlTrace().noNPlusOne())
                .andExpect(sqlTrace().maxQueries(1))
                .andExpect(sqlTrace().maxSelects(1))
                .andExpect(sqlTrace().noDuplicateQueries())
                .andExpect(sqlTrace().noOsiv())
                .andExpect(sqlTrace().maxSqlTimeMs(50));

        assertThatThrownBy(() -> mvc.perform(get("/n1").header(StudioTraceFilter.HEADER_TRACE, "mvc-n1"))
                .andExpect(sqlTrace().noNPlusOne()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("N+1");

        // Custom higher threshold passes
        mvc.perform(get("/n1").header(StudioTraceFilter.HEADER_TRACE, "mvc-n1-ok"))
                .andExpect(sqlTrace().noNPlusOne(4));

        assertThatThrownBy(() -> mvc.perform(get("/dup").header(StudioTraceFilter.HEADER_TRACE, "mvc-dup"))
                .andExpect(sqlTrace().noDuplicateQueries()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Duplicate");

        assertThatThrownBy(() -> mvc.perform(get("/osiv").header(StudioTraceFilter.HEADER_TRACE, "mvc-osiv"))
                .andExpect(sqlTrace().noOsiv()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("OSIV");

        assertThatThrownBy(() -> mvc.perform(get("/clean").header(StudioTraceFilter.HEADER_TRACE, "mvc-time"))
                .andExpect(sqlTrace().maxSqlTimeMs(0)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("time");
    }

    @Test
    void supportsStandaloneContextFallbackAndFailsClearlyWhenNoTracePresent() throws Exception {
        MockMvc standalone = MockMvcBuilders.standaloneSetup(new SampleController()).build();

        StudioTraceContext ctx = new StudioTraceContext("standalone-ctx");
        StudioTraceContextHolder.set(ctx);
        standalone.perform(get("/clean"))
                .andExpect(status().isOk())
                .andExpect(sqlTrace().noNPlusOne())
                .andExpect(sqlTrace().maxQueries(1));

        StudioTraceContextHolder.clear();
        assertThatThrownBy(() -> standalone.perform(get("/clean")).andExpect(sqlTrace().noNPlusOne()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("No SQL trace record found");
    }
}
