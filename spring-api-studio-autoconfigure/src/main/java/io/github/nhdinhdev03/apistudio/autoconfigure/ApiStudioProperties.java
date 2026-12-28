package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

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
    }
}
