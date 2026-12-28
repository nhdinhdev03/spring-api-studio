package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.NPlusOneAnalyzer;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import jakarta.servlet.ServletContext;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

/**
 * Spring {@code MockMvc} result matchers for asserting SQL profiling invariants on HTTP responses.
 */
public final class StudioMockMvcResultMatchers {

    private static final String HEADER_TRACE = "X-Api-Studio-Trace";
    private static final String HEADER_TRACE_ID = "X-Api-Studio-Trace-Id";
    private static final String WEB_APP_CONTEXT_UTILS_CLASS =
            "org.springframework.web.context.support.WebApplicationContextUtils";

    private StudioMockMvcResultMatchers() {
    }

    /**
     * Returns fluent SQL trace {@link ResultMatcher} factories for {@code MockMvc#andExpect(...)}.
     */
    public static SqlTraceResultMatchers sqlTrace() {
        return new SqlTraceResultMatchers();
    }

    /**
     * Fluent factory for SQL-oriented MockMvc {@link ResultMatcher}s.
     */
    public static final class SqlTraceResultMatchers {

        private SqlTraceResultMatchers() {
        }

        /**
         * Asserts no N+1 SELECT pattern using the default threshold of {@code 3}.
         */
        public ResultMatcher noNPlusOne() {
            return noNPlusOne(SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD);
        }

        /**
         * Asserts no N+1 SELECT pattern using the given repetition threshold.
         */
        public ResultMatcher noNPlusOne(int threshold) {
            int effective = Math.max(2, threshold);
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            -1, -1, -1L,
                            true, effective,
                            false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                            false
                    )
            );
        }

        /**
         * Asserts total executed SQL queries do not exceed {@code max}.
         */
        public ResultMatcher maxQueries(int max) {
            if (max < 0) {
                throw new IllegalArgumentException("max must be >= 0, got " + max);
            }
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            max, -1, -1L,
                            false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                            false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                            false
                    )
            );
        }

        /**
         * Asserts executed {@code SELECT} queries do not exceed {@code max}.
         */
        public ResultMatcher maxSelects(int max) {
            if (max < 0) {
                throw new IllegalArgumentException("max must be >= 0, got " + max);
            }
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            -1, max, -1L,
                            false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                            false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                            false
                    )
            );
        }

        /**
         * Asserts no exact duplicate SELECT queries using the default threshold of {@code 2}.
         */
        public ResultMatcher noDuplicateQueries() {
            return noDuplicateQueries(SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD);
        }

        /**
         * Asserts no exact duplicate SELECT queries using the given repetition threshold.
         */
        public ResultMatcher noDuplicateQueries(int threshold) {
            int effective = Math.max(2, threshold);
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            -1, -1, -1L,
                            false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                            true, effective,
                            false
                    )
            );
        }

        /**
         * Asserts no SQL query was triggered by OSIV lazy-loading during view or JSON serialization.
         */
        public ResultMatcher noOsiv() {
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            -1, -1, -1L,
                            false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                            false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                            true
                    )
            );
        }

        /**
         * Asserts cumulative SQL execution time does not exceed {@code maxMs} milliseconds.
         */
        public ResultMatcher maxSqlTimeMs(long maxMs) {
            if (maxMs < 0) {
                throw new IllegalArgumentException("maxMs must be >= 0, got " + maxMs);
            }
            return result -> assertConstraints(
                    result,
                    new SqlAssertionFormatter.SqlConstraints(
                            -1, -1, maxMs,
                            false, SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD,
                            false, SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD,
                            false
                    )
            );
        }
    }

    private static void assertConstraints(MvcResult result, SqlAssertionFormatter.SqlConstraints constraints) {
        ApiTraceRecord trace = resolveTrace(
                result,
                constraints.nPlusOneThreshold(),
                constraints.duplicateThreshold(),
                SqlAssertionFormatter.DEFAULT_SLOW_QUERY_MS
        );
        SqlAssertionFormatter.EvaluationResult eval = SqlAssertionFormatter.evaluate(trace, constraints);
        if (eval.hasViolations()) {
            String subject = formatRequestSubject(result, trace);
            throw new AssertionError(SqlAssertionFormatter.formatReport(subject, trace, eval));
        }
    }

    private static ApiTraceRecord resolveTrace(
            MvcResult result,
            int nPlusOneThreshold,
            int duplicateThreshold,
            long slowQueryMs
    ) {
        String traceId = result.getResponse().getHeader(HEADER_TRACE_ID);
        if (traceId != null && !traceId.isBlank()
                && ClassUtils.isPresent(WEB_APP_CONTEXT_UTILS_CLASS, StudioMockMvcResultMatchers.class.getClassLoader())) {
            ApiTraceRecord stored = ServletTraceLookup.findTrace(result, traceId.trim());
            if (stored != null) {
                return reanalyzeForThresholds(stored, nPlusOneThreshold, duplicateThreshold, slowQueryMs);
            }
        }

        StudioTraceContext active = StudioTraceContextHolder.get();
        if (active != null) {
            return SqlProfilerSession.buildTraceRecord(
                    active.getTraceId(),
                    SqlAssertionFormatter.safeText(result.getRequest().getMethod(), "MOCKMVC"),
                    SqlAssertionFormatter.safeText(result.getRequest().getRequestURI(), "/"),
                    active,
                    nPlusOneThreshold,
                    duplicateThreshold,
                    slowQueryMs
            );
        }

        throw new AssertionError(
                "No SQL trace record found for MockMvc request ["
                        + result.getRequest().getMethod() + " " + result.getRequest().getRequestURI()
                        + "]. Register StudioTraceFilter (send header '" + HEADER_TRACE
                        + ": true' or enable trace-all-requests) or execute inside an active StudioTraceContext."
        );
    }

    private static ApiTraceRecord reanalyzeForThresholds(
            ApiTraceRecord stored,
            int nPlusOneThreshold,
            int duplicateThreshold,
            long slowQueryMs
    ) {
        NPlusOneAnalyzer.AnalysisResult analysis = NPlusOneAnalyzer.analyze(
                SqlAssertionFormatter.safeQueries(stored),
                nPlusOneThreshold,
                duplicateThreshold,
                slowQueryMs
        );
        return new ApiTraceRecord(
                stored.traceId(),
                stored.method(),
                stored.path(),
                stored.queryString(),
                stored.status(),
                stored.durationMs(),
                stored.startedAt(),
                analysis.queries().size(),
                analysis.totalSqlMs(),
                analysis.slowQueryCount(),
                analysis.nPlusOneDetected(),
                analysis.findings(),
                analysis.queries(),
                analysis.duplicateQueryCount(),
                analysis.duplicateFindings(),
                stored.totalExecutedSqlCount(),
                stored.sqlTruncated(),
                stored.totalConnectionWaitMs(),
                stored.connectionAcquisitions(),
                stored.transactionCommits(),
                stored.transactionRollbacks(),
                analysis.osivQueryCount(),
                stored.failed()
        );
    }

    private static String formatRequestSubject(MvcResult result, ApiTraceRecord trace) {
        String method = SqlAssertionFormatter.safeText(result.getRequest().getMethod(), trace.method());
        String uri = SqlAssertionFormatter.safeText(result.getRequest().getRequestURI(), trace.path());
        return method + " " + uri + " (traceId=" + SqlAssertionFormatter.safeText(trace.traceId(), "unknown") + ")";
    }

    /**
     * Isolated inner class referencing {@code jakarta.servlet.ServletContext} and Spring Web classes
     * so loading {@link StudioMockMvcResultMatchers} remains {@code NoClassDefFoundError}-free when
     * optional servlet/webmvc dependencies are absent.
     */
    private static final class ServletTraceLookup {

        private ServletTraceLookup() {
        }

        static ApiTraceRecord findTrace(MvcResult result, String traceId) {
            ServletContext servletContext = result.getRequest().getServletContext();
            if (servletContext == null) {
                return null;
            }
            WebApplicationContext wac = WebApplicationContextUtils.getWebApplicationContext(servletContext);
            if (wac == null) {
                return null;
            }
            StudioTraceStore store = wac.getBeanProvider(StudioTraceStore.class).getIfAvailable();
            if (store == null) {
                return null;
            }
            return store.findById(traceId).orElse(null);
        }
    }
}
