package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuration properties for Spring API Studio.
 */
@ConfigurationProperties(prefix = "spring.api-studio")
public class ApiStudioProperties {

    /**
     * Master switch to enable or disable Spring API Studio endpoints and UI.
     */
    private boolean enabled = true;

    /**
     * Base path where the embedded Studio UI and internal endpoints are mounted.
     */
    private String path = "/api-studio";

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
     */
    public String normalizedPath() {
        String p = (path == null || path.isBlank()) ? "/api-studio" : path.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p;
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
         * Duration threshold in milliseconds above which a SQL statement is marked slow.
         */
        private long slowQueryMs = 100;

        /**
         * Maximum number of recent API trace records kept in memory.
         */
        private int maxTraces = 200;

        /**
         * Captures bound PreparedStatement parameters for inline SQL preview.
         */
        private boolean captureParameters = true;

        /**
         * Masks potentially sensitive string parameters (passwords, tokens, secrets) in previews.
         */
        private boolean maskSensitiveParameters = true;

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
    }

    public static class ScenarioConfig {
        private String id;
        private String title;
        private String category = "Practice";
        private String difficulty = "Beginner";
        private String description;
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

    public static class ScenarioStepConfig {
        private String label;
        private String method = "GET";
        private String path;
        private String body;
        private boolean useAuth = true;
        private String expected;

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
    }
}
