package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Configuration properties for Spring API Studio.
 */
@ConfigurationProperties(prefix = "spring.api-studio")
public class ApiStudioProperties {

    /**
     * Default base path used when the configured path is blank or {@code "/"}.
     */
    public static final String DEFAULT_PATH = "/api-studio";

    /**
     * Master switch to enable or disable Spring API Studio endpoints, filters, and UI.
     */
    private boolean enabled = true;

    /**
     * Base path where the embedded Studio UI and internal endpoints are mounted.
     * Blank values or {@code "/"} fall back safely to {@code "/api-studio"}.
     */
    private String path = DEFAULT_PATH;

    /**
     * Title displayed in the Studio header and browser tab.
     */
    private String title = "Spring API Studio";

    /**
     * OpenAPI JSON specification path used to enrich endpoint metadata when present.
     */
    private String openApiPath = "/v3/api-docs";

    /**
     * When true, traces every HTTP request even without the X-Api-Studio-Trace header.
     */
    private boolean traceAllRequests = false;

    /**
     * Explicit opt-in override allowing Spring API Studio to activate even when an active
     * Spring profile matches {@link #blockedProfiles}. Defaults to {@code false} as a production fail-safe.
     */
    private boolean allowInProduction = false;

    /**
     * Profile tokens for which Spring API Studio disables itself automatically unless
     * {@link #allowInProduction} is set to {@code true}. Active profiles are also tokenized on
     * {@code '-'}, {@code '_'}, and {@code '.'} so names like {@code prod-us} or {@code prd_eu} match.
     */
    private List<String> blockedProfiles = new ArrayList<>(List.of("prod", "production", "prd"));

    /**
     * Ant path patterns (relative to the servlet context path) excluded from request tracing.
     */
    private List<String> excludePaths = new ArrayList<>(List.of(
            "/actuator/**",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/favicon.ico"
    ));

    /**
     * Maximum response body bytes buffered when an explicit trace header is sent.
     * Responses exceeding this threshold seamlessly switch to direct streaming pass-through.
     */
    private int maxResponseBufferBytes = 1_048_576;

    /**
     * When true, suppresses profiler metric response headers ({@code Duration-Ms}, {@code Sql-Count},
     * {@code Sql-Time-Ms}, {@code NPlusOne}) on HTTP 401 and 403 responses.
     */
    private boolean suppressHeadersOnAuthFailure = true;

    /**
     * SQL and N+1 query profiler settings.
     */
    private SqlProfiler sqlProfiler = new SqlProfiler();

    /**
     * Optional guided practice scenarios displayed in the Studio Labs panel.
     */
    private List<ScenarioConfig> scenarios = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getOpenApiPath() {
        return openApiPath;
    }

    public void setOpenApiPath(String openApiPath) {
        this.openApiPath = openApiPath;
    }

    public boolean isTraceAllRequests() {
        return traceAllRequests;
    }

    public void setTraceAllRequests(boolean traceAllRequests) {
        this.traceAllRequests = traceAllRequests;
    }

    public boolean isAllowInProduction() {
        return allowInProduction;
    }

    public void setAllowInProduction(boolean allowInProduction) {
        this.allowInProduction = allowInProduction;
    }

    public List<String> getBlockedProfiles() {
        return blockedProfiles;
    }

    public void setBlockedProfiles(List<String> blockedProfiles) {
        this.blockedProfiles = blockedProfiles == null ? new ArrayList<>() : new ArrayList<>(blockedProfiles);
    }

    public List<String> getExcludePaths() {
        return excludePaths;
    }

    public void setExcludePaths(List<String> excludePaths) {
        this.excludePaths = excludePaths == null ? new ArrayList<>() : new ArrayList<>(excludePaths);
    }

    public int getMaxResponseBufferBytes() {
        return maxResponseBufferBytes;
    }

    public void setMaxResponseBufferBytes(int maxResponseBufferBytes) {
        this.maxResponseBufferBytes = Math.max(0, maxResponseBufferBytes);
    }

    public boolean isSuppressHeadersOnAuthFailure() {
        return suppressHeadersOnAuthFailure;
    }

    public void setSuppressHeadersOnAuthFailure(boolean suppressHeadersOnAuthFailure) {
        this.suppressHeadersOnAuthFailure = suppressHeadersOnAuthFailure;
    }

    public SqlProfiler getSqlProfiler() {
        return sqlProfiler;
    }

    public void setSqlProfiler(SqlProfiler sqlProfiler) {
        this.sqlProfiler = sqlProfiler == null ? new SqlProfiler() : sqlProfiler;
    }

    public List<ScenarioConfig> getScenarios() {
        return scenarios;
    }

    public void setScenarios(List<ScenarioConfig> scenarios) {
        this.scenarios = scenarios == null ? new ArrayList<>() : scenarios;
    }

    /**
     * Returns the base path normalized with a leading slash and no trailing slash.
     * Blank values and root ({@code "/"}) fall back safely to {@link #DEFAULT_PATH}.
     */
    public String normalizedPath() {
        if (path == null || path.isBlank()) {
            return DEFAULT_PATH;
        }
        String p = path.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return "/".equals(p) ? DEFAULT_PATH : p;
    }

    /**
     * Returns the OpenAPI path normalized with a leading slash.
     */
    public String normalizedOpenApiPath() {
        String p = (openApiPath == null || openApiPath.isBlank()) ? "/v3/api-docs" : openApiPath.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        return p;
    }

    /**
     * Checks whether any active Spring profile matches one of the configured blocked profile names.
     * Each active profile is checked both verbatim and tokenized on {@code [-_.]} so values like
     * {@code prod-us}, {@code production-k8s}, and {@code prd_eu} are detected reliably.
     *
     * @param activeProfiles  active Spring profile names
     * @param blockedProfiles blocked profile names or tokens
     * @return {@code true} if at least one active profile matches a blocked profile
     */
    public static boolean isBlockedProfile(String[] activeProfiles, List<String> blockedProfiles) {
        if (activeProfiles == null || activeProfiles.length == 0
                || blockedProfiles == null || blockedProfiles.isEmpty()) {
            return false;
        }
        Set<String> normalizedBlocked = new HashSet<>();
        for (String blocked : blockedProfiles) {
            if (blocked != null) {
                String trimmed = blocked.trim().toLowerCase(Locale.ROOT);
                if (!trimmed.isEmpty()) {
                    normalizedBlocked.add(trimmed);
                }
            }
        }
        if (normalizedBlocked.isEmpty()) {
            return false;
        }
        for (String active : activeProfiles) {
            if (active == null) {
                continue;
            }
            String lower = active.trim().toLowerCase(Locale.ROOT);
            if (lower.isEmpty()) {
                continue;
            }
            if (normalizedBlocked.contains(lower)) {
                return true;
            }
            String[] tokens = lower.split("[-_.]");
            for (String token : tokens) {
                if (!token.isEmpty() && normalizedBlocked.contains(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * SQL and N+1 query profiler settings.
     */
    public static class SqlProfiler {

        /**
         * Enables JDBC DataSource wrapping for per-request SQL and N+1 detection.
         */
        private boolean enabled = true;

        /**
         * Minimum repeated normalized SELECT executions in one request to trigger an N+1 finding.
         */
        private int nPlusOneThreshold = 3;

        /**
         * Minimum identical rendered SELECT executions in one request to trigger a duplicate query finding.
         */
        private int duplicateQueryThreshold = 2;

        /**
         * Row count threshold used by the UI and diagnostics to highlight unusually large result sets.
         */
        private int largeResultThreshold = 500;

        /**
         * Duration threshold in milliseconds above which a SQL statement is marked slow.
         */
        private long slowQueryMs = 100;

        /**
         * Maximum number of recent API trace records kept in memory.
         */
        private int maxTraces = 200;

        /**
         * Maximum number of SQL events stored per trace before truncation kicks in.
         * Total executed SQL statements continue to be counted.
         */
        private int maxQueriesPerRequest = 500;

        /**
         * Captures bound PreparedStatement parameters for inline SQL preview.
         */
        private boolean captureParameters = true;

        /**
         * Masks potentially sensitive string parameters (passwords, tokens, secrets) in previews.
         */
        private boolean maskSensitiveParameters = true;

        /**
         * Captures application call-site frames and detects OSIV lazy loading during traced SQL execution.
         */
        private boolean captureStackTrace = true;

        /**
         * Optional package prefixes used to identify application frames in SQL stack traces.
         * When empty, Spring Boot auto-configuration packages are inferred automatically.
         */
        private List<String> basePackages = new ArrayList<>();

        /**
         * Tracks ResultSet rows iterated and DML affected row counts during traced requests.
         */
        private boolean trackRowCount = true;

        /**
         * Opt-in safe SQL EXPLAIN execution settings.
         */
        private Explain explain = new Explain();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getNPlusOneThreshold() {
            return nPlusOneThreshold;
        }

        public void setNPlusOneThreshold(int nPlusOneThreshold) {
            this.nPlusOneThreshold = Math.max(2, nPlusOneThreshold);
        }

        public int getDuplicateQueryThreshold() {
            return duplicateQueryThreshold;
        }

        public void setDuplicateQueryThreshold(int duplicateQueryThreshold) {
            this.duplicateQueryThreshold = Math.max(2, duplicateQueryThreshold);
        }

        public int getLargeResultThreshold() {
            return largeResultThreshold;
        }

        public void setLargeResultThreshold(int largeResultThreshold) {
            this.largeResultThreshold = Math.max(1, largeResultThreshold);
        }

        public long getSlowQueryMs() {
            return slowQueryMs;
        }

        public void setSlowQueryMs(long slowQueryMs) {
            this.slowQueryMs = Math.max(1L, slowQueryMs);
        }

        public int getMaxTraces() {
            return maxTraces;
        }

        public void setMaxTraces(int maxTraces) {
            this.maxTraces = Math.max(10, maxTraces);
        }

        public int getMaxQueriesPerRequest() {
            return maxQueriesPerRequest;
        }

        public void setMaxQueriesPerRequest(int maxQueriesPerRequest) {
            this.maxQueriesPerRequest = Math.max(10, maxQueriesPerRequest);
        }

        public boolean isCaptureParameters() {
            return captureParameters;
        }

        public void setCaptureParameters(boolean captureParameters) {
            this.captureParameters = captureParameters;
        }

        public boolean isMaskSensitiveParameters() {
            return maskSensitiveParameters;
        }

        public void setMaskSensitiveParameters(boolean maskSensitiveParameters) {
            this.maskSensitiveParameters = maskSensitiveParameters;
        }

        public boolean isCaptureStackTrace() {
            return captureStackTrace;
        }

        public void setCaptureStackTrace(boolean captureStackTrace) {
            this.captureStackTrace = captureStackTrace;
        }

        public List<String> getBasePackages() {
            return basePackages;
        }

        public void setBasePackages(List<String> basePackages) {
            this.basePackages = basePackages == null ? new ArrayList<>() : new ArrayList<>(basePackages);
        }

        public boolean isTrackRowCount() {
            return trackRowCount;
        }

        public void setTrackRowCount(boolean trackRowCount) {
            this.trackRowCount = trackRowCount;
        }

        public Explain getExplain() {
            return explain;
        }

        public void setExplain(Explain explain) {
            this.explain = explain == null ? new Explain() : explain;
        }

        /**
         * Opt-in settings for executing database {@code EXPLAIN} plans on recorded SELECT queries.
         */
        public static class Explain {

            /**
             * Enables the {@code EXPLAIN} endpoint for recorded SELECT queries. Defaults to {@code false}.
             */
            private boolean enabled = false;

            /**
             * When true, uses {@code EXPLAIN ANALYZE} (inside a rolled-back read-only transaction when supported).
             * Defaults to {@code false}.
             */
            private boolean analyze = false;

            /**
             * Query timeout in seconds applied when executing {@code EXPLAIN}.
             */
            private int timeoutSeconds = 5;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public boolean isAnalyze() {
                return analyze;
            }

            public void setAnalyze(boolean analyze) {
                this.analyze = analyze;
            }

            public int getTimeoutSeconds() {
                return timeoutSeconds;
            }

            public void setTimeoutSeconds(int timeoutSeconds) {
                this.timeoutSeconds = Math.max(1, timeoutSeconds);
            }
        }
    }

    /**
     * Configuration for a guided API practice scenario displayed in Studio Labs.
     */
    public static class ScenarioConfig {

        /**
         * Unique scenario identifier.
         */
        private String id;

        /**
         * Short human-readable scenario title.
         */
        private String title;

        /**
         * Category label used to group scenarios in the UI.
         */
        private String category = "Practice";

        /**
         * Difficulty label (for example: Beginner, Intermediate, Advanced).
         */
        private String difficulty = "Beginner";

        /**
         * Description explaining what the scenario demonstrates or tests.
         */
        private String description;

        /**
         * Ordered sequence of HTTP steps executed by the scenario.
         */
        private List<ScenarioStepConfig> steps = new ArrayList<>();

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getDifficulty() {
            return difficulty;
        }

        public void setDifficulty(String difficulty) {
            this.difficulty = difficulty;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public List<ScenarioStepConfig> getSteps() {
            return steps;
        }

        public void setSteps(List<ScenarioStepConfig> steps) {
            this.steps = steps == null ? new ArrayList<>() : steps;
        }
    }

    /**
     * Configuration for a single HTTP step within a {@link ScenarioConfig}.
     */
    public static class ScenarioStepConfig {

        /**
         * Short label describing the step.
         */
        private String label;

        /**
         * HTTP method for this step (defaults to {@code GET}).
         */
        private String method = "GET";

        /**
         * Target request path (supports Studio variable placeholders such as {@code {{id}}}).
         */
        private String path;

        /**
         * Optional JSON request body sent with the step.
         */
        private String body;

        /**
         * Whether to attach the active Studio authorization header when executing the step.
         */
        private boolean useAuth = true;

        /**
         * Optional human-readable description of the expected outcome.
         */
        private String expected;

        /**
         * Optional automated assertions evaluated against the HTTP response and SQL trace.
         */
        private StepAssertionsConfig assertions;

        /**
         * Optional map of variable name to JSON path expression extracted from the response body
         * for reuse by subsequent steps.
         */
        private Map<String, String> captureVars = new LinkedHashMap<>();

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public String getMethod() {
            return method;
        }

        public void setMethod(String method) {
            this.method = method;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public String getBody() {
            return body;
        }

        public void setBody(String body) {
            this.body = body;
        }

        public boolean isUseAuth() {
            return useAuth;
        }

        public void setUseAuth(boolean useAuth) {
            this.useAuth = useAuth;
        }

        public String getExpected() {
            return expected;
        }

        public void setExpected(String expected) {
            this.expected = expected;
        }

        public StepAssertionsConfig getAssertions() {
            return assertions;
        }

        public void setAssertions(StepAssertionsConfig assertions) {
            this.assertions = assertions;
        }

        public Map<String, String> getCaptureVars() {
            return captureVars;
        }

        public void setCaptureVars(Map<String, String> captureVars) {
            this.captureVars = captureVars == null ? new LinkedHashMap<>() : new LinkedHashMap<>(captureVars);
        }
    }

    /**
     * Declarative response and SQL profiler assertions for a {@link ScenarioStepConfig}.
     */
    public static class StepAssertionsConfig {

        /**
         * Expected HTTP response status code.
         */
        private Integer status;

        /**
         * Maximum permitted SQL statement count for the step.
         */
        private Integer maxSqlCount;

        /**
         * Expected N+1 detection state ({@code true} or {@code false}).
         */
        private Boolean expectNPlusOne;

        /**
         * Expected slow-query presence ({@code true} or {@code false}).
         */
        private Boolean expectSlowQuery;

        /**
         * Expected exact duplicate-query presence ({@code true} or {@code false}).
         */
        private Boolean expectDuplicateQuery;

        /**
         * Maximum permitted end-to-end latency in milliseconds.
         */
        private Long maxLatencyMs;

        /**
         * Substring that must appear in the HTTP response body.
         */
        private String bodyContains;

        public Integer getStatus() {
            return status;
        }

        public void setStatus(Integer status) {
            this.status = status;
        }

        public Integer getMaxSqlCount() {
            return maxSqlCount;
        }

        public void setMaxSqlCount(Integer maxSqlCount) {
            this.maxSqlCount = maxSqlCount;
        }

        public Boolean getExpectNPlusOne() {
            return expectNPlusOne;
        }

        public void setExpectNPlusOne(Boolean expectNPlusOne) {
            this.expectNPlusOne = expectNPlusOne;
        }

        public Boolean getExpectSlowQuery() {
            return expectSlowQuery;
        }

        public void setExpectSlowQuery(Boolean expectSlowQuery) {
            this.expectSlowQuery = expectSlowQuery;
        }

        public Boolean getExpectDuplicateQuery() {
            return expectDuplicateQuery;
        }

        public void setExpectDuplicateQuery(Boolean expectDuplicateQuery) {
            this.expectDuplicateQuery = expectDuplicateQuery;
        }

        public Long getMaxLatencyMs() {
            return maxLatencyMs;
        }

        public void setMaxLatencyMs(Long maxLatencyMs) {
            this.maxLatencyMs = maxLatencyMs;
        }

        public String getBodyContains() {
            return bodyContains;
        }

        public void setBodyContains(String bodyContains) {
            this.bodyContains = bodyContains;
        }
    }
}
