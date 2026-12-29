package io.github.nhdinhdev03.apistudio.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import io.github.nhdinhdev03.apistudio.profiler.SqlExplainService;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StudioControllerWebMvcTest {

    private static final Pattern ASSET_VERSION_PATTERN = Pattern.compile("/api-studio/assets/app\\.js\\?v=([0-9a-f]{12})");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private StudioTraceStore traceStore;
    private DataSource h2DataSource;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        String dbName = "ctrl_mvc_" + UUID.randomUUID().toString().replace("-", "");
        h2DataSource = new DriverManagerDataSource("jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1", "sa", "");
        try (Connection conn = h2DataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE widgets (id INT PRIMARY KEY, name VARCHAR(64))");
            st.execute("INSERT INTO widgets (id, name) VALUES (1, 'alpha'), (2, 'beta')");
        }
        traceStore = new StudioTraceStore(50);
        mockMvc = buildMockMvc(new MockEnvironment(), false, true);
    }

    private MockMvc buildMockMvc(MockEnvironment env, boolean allowInProduction, boolean explainEnabled) {
        ApiStudioProperties props = new ApiStudioProperties();
        props.setTitle("Studio <script>alert(1)</script>");
        props.setAllowInProduction(allowInProduction);
        props.getSqlProfiler().getExplain().setEnabled(explainEnabled);

        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        GenericWebApplicationContext wac = new GenericWebApplicationContext(new MockServletContext());
        wac.refresh();
        mapping.setApplicationContext(wac);
        mapping.afterPropertiesSet();

        StudioEndpointIntrospector introspector = new StudioEndpointIntrospector(mapping, objectMapper);
        SqlExplainService explainService = new SqlExplainService(h2DataSource, traceStore, explainEnabled, false, 5);
        StudioController controller = new StudioController(
                props, introspector, traceStore, env, objectMapper, true, List.of(), explainService
        );
        controller.registerRoutes(mapping);

        RequestMappingHandlerAdapter adapter = new RequestMappingHandlerAdapter();
        adapter.setMessageConverters(List.of(
                new ByteArrayHttpMessageConverter(),
                new StringHttpMessageConverter(StandardCharsets.UTF_8),
                new MappingJackson2HttpMessageConverter(objectMapper)
        ));
        adapter.setApplicationContext(wac);
        adapter.afterPropertiesSet();

        wac.getBeanFactory().registerSingleton("handlerMapping", mapping);
        wac.getBeanFactory().registerSingleton("handlerAdapter", adapter);

        return MockMvcBuilders.webAppContextSetup(wac).build();
    }

    @Test
    void rendersEscapedJsonConfigAndStrictSecurityHeaders() throws Exception {
        MvcResult result = mockMvc.perform(get("/api-studio"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("script-src 'self'")))
                .andReturn();

        String html = result.getResponse().getContentAsString();
        assertThat(html)
                .contains("<script id=\"studio-config\" type=\"application/json\">")
                .doesNotContain("__SPRING_API_STUDIO_CONFIG__")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
                .contains("\\u003cscript\\u003ealert(1)\\u003c/script\\u003e");
    }

    @Test
    void servesVersionedImmutableAssetsWithEtagAndNotModifiedAndRejectsTraversal() throws Exception {
        String html = mockMvc.perform(get("/api-studio"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        Matcher matcher = ASSET_VERSION_PATTERN.matcher(html);
        assertThat(matcher.find()).isTrue();
        String hash = matcher.group(1);

        // Versioned request -> immutable cache + ETag
        MvcResult assetRes = mockMvc.perform(get("/api-studio/assets/app.js").param("v", hash))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"" + hash + "\""))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("immutable")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();
        assertThat(assetRes.getResponse().getContentAsByteArray()).isNotEmpty();

        // Matching ETag -> 304 Not Modified
        mockMvc.perform(get("/api-studio/assets/app.js").param("v", hash).header("If-None-Match", "\"" + hash + "\""))
                .andExpect(status().isNotModified());

        // Unversioned -> no-cache
        mockMvc.perform(get("/api-studio/assets/app.css"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-cache")));

        // Traversal / unknown asset -> 404 or 400
        int traversalStatus = mockMvc.perform(get("/api-studio/assets/..%2F..%2Fapplication.yml"))
                .andReturn().getResponse().getStatus();
        assertThat(traversalStatus).isIn(400, 404);
        mockMvc.perform(get("/api-studio/assets/missing.js"))
                .andExpect(status().isNotFound());
    }

    @Test
    void supportsEndpointsRefreshCompareWithRegressionAndDeleteTraces() throws Exception {
        mockMvc.perform(get("/api-studio/internal/endpoints").param("refresh", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        traceStore.record(sampleTrace("clean-base", false, 1));
        traceStore.record(sampleTrace("regressed-cand", true, 5));

        mockMvc.perform(get("/api-studio/internal/traces/compare")
                        .param("baseline", "clean-base")
                        .param("candidate", "regressed-cand"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nPlusOneRegressed").value(true))
                .andExpect(jsonPath("$.nPlusOneResolved").value(false))
                .andExpect(jsonPath("$.sqlCountDelta").value(4));

        mockMvc.perform(get("/api-studio/internal/traces/compare")
                        .param("baseline", "missing")
                        .param("candidate", "clean-base"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api-studio/internal/traces"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api-studio/internal/traces/clean-base"))
                .andExpect(status().isNotFound());
    }

    @Test
    void enforcesExplainStatusCodesAcrossDisabledMissingBadSqlAndValidH2Select() throws Exception {
        SqlQueryEvent validSelect = new SqlQueryEvent(1, "SELECT id, name FROM widgets WHERE id = ?",
                "SELECT id, name FROM widgets WHERE id = 1", List.of("1"), "SELECT id, name FROM widgets WHERE id = ?",
                "SELECT", "widgets", 1.2, 0, false, false);
        SqlQueryEvent dml = new SqlQueryEvent(2, "DELETE FROM widgets WHERE id = 1",
                "DELETE FROM widgets WHERE id = 1", List.of(), "DELETE FROM widgets WHERE id = ?",
                "DELETE", "widgets", 1.0, 0, false, false);
        SqlQueryEvent redacted = new SqlQueryEvent(3, "SELECT id FROM widgets WHERE name = ?",
                "SELECT id FROM widgets WHERE name = '***REDACTED***'", List.of("'***REDACTED***'"),
                "SELECT id FROM widgets WHERE name = ?", "SELECT", "widgets", 1.0, 0, false, false);
        SqlQueryEvent writableCte = new SqlQueryEvent(4,
                "WITH d AS (DELETE FROM widgets WHERE id = 1 RETURNING id) SELECT id FROM d",
                "WITH d AS (DELETE FROM widgets WHERE id = 1 RETURNING id) SELECT id FROM d",
                List.of(), "WITH d AS (DELETE FROM widgets WHERE id = ? RETURNING id) SELECT id FROM d",
                "SELECT", "d", 1.0, 0, false, false);

        traceStore.record(new ApiTraceRecord(
                "ex-trace", "GET", "/test", null, 200, 5.0, "2026-12-28T00:00:00Z",
                4, 4.2, 0, false, List.of(), List.of(validSelect, dml, redacted, writableCte)
        ));

        // 200 valid SELECT
        MvcResult okExplain = mockMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/1/explain"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode plan = objectMapper.readTree(okExplain.getResponse().getContentAsString());
        assertThat(plan.get("dialect").asText()).isEqualTo("h2");
        assertThat(plan.get("rawPlan").asText()).isNotBlank();

        // 400 non-SELECT, redacted, & writable CTE
        mockMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/2/explain"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/3/explain"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/4/explain"))
                .andExpect(status().isBadRequest());

        // 404 missing trace / query
        mockMvc.perform(post("/api-studio/internal/traces/no-such/queries/1/explain"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/99/explain"))
                .andExpect(status().isNotFound());

        // 403 when disabled
        MockMvc disabledExplainMvc = buildMockMvc(new MockEnvironment(), false, false);
        disabledExplainMvc.perform(post("/api-studio/internal/traces/ex-trace/queries/1/explain"))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsForbiddenDefenseInDepthWhenActiveProfileIsProd() throws Exception {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        MockMvc prodMvc = buildMockMvc(prodEnv, false, false);

        prodMvc.perform(get("/api-studio")).andExpect(status().isForbidden());
        prodMvc.perform(get("/api-studio/internal/info")).andExpect(status().isForbidden());
        prodMvc.perform(get("/api-studio/assets/app.js")).andExpect(status().isForbidden());
    }

    private ApiTraceRecord sampleTrace(String id, boolean nPlusOne, int sqlCount) {
        return new ApiTraceRecord(
                id, "GET", "/orders", null, 200, 12.0, "2026-12-28T00:00:00Z",
                sqlCount, 5.0, 0, nPlusOne, List.of(), List.of()
        );
    }
}
