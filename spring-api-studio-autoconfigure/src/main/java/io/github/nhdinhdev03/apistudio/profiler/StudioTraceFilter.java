package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Servlet filter that activates per-request SQL tracing when X-Api-Studio-Trace is sent
 * or when spring.api-studio.trace-all-requests is enabled.
 */
public class StudioTraceFilter extends OncePerRequestFilter {

    public static final String HEADER_TRACE = "X-Api-Studio-Trace";
    public static final String HEADER_TRACE_ID = "X-Api-Studio-Trace-Id";
    public static final String HEADER_DURATION_MS = "X-Api-Studio-Duration-Ms";
    public static final String HEADER_SQL_COUNT = "X-Api-Studio-Sql-Count";
    public static final String HEADER_SQL_TIME_MS = "X-Api-Studio-Sql-Time-Ms";
    public static final String HEADER_N_PLUS_ONE = "X-Api-Studio-NPlusOne";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final ApiStudioProperties properties;
    private final StudioTraceStore traceStore;

    public StudioTraceFilter(ApiStudioProperties properties, StudioTraceStore traceStore) {
        this.properties = properties;
        this.traceStore = traceStore;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String basePath = properties.normalizedPath();
        return uri != null && (uri.equals(basePath) || uri.startsWith(basePath + "/"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String requestedTrace = request.getHeader(HEADER_TRACE);
        boolean explicitTrace = requestedTrace != null && !requestedTrace.isBlank();
        if (!explicitTrace && !properties.isTraceAllRequests()) {
            filterChain.doFilter(request, response);
            return;
        }

        String traceId = resolveTraceId(requestedTrace);
        StudioTraceContext context = new StudioTraceContext(traceId);
        StudioTraceContextHolder.set(context);

        if (explicitTrace) {
            ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
            try {
                filterChain.doFilter(request, wrapped);
            } finally {
                try {
                    ApiTraceRecord trace = finalizeAndStore(request, wrapped.getStatus(), context);
                    wrapped.setHeader(HEADER_TRACE_ID, trace.traceId());
                    wrapped.setHeader(HEADER_DURATION_MS, String.valueOf(trace.durationMs()));
                    wrapped.setHeader(HEADER_SQL_COUNT, String.valueOf(trace.sqlCount()));
                    wrapped.setHeader(HEADER_SQL_TIME_MS, String.valueOf(trace.totalSqlMs()));
                    wrapped.setHeader(HEADER_N_PLUS_ONE, String.valueOf(trace.nPlusOneDetected()));
                    wrapped.copyBodyToResponse();
                } finally {
                    StudioTraceContextHolder.clear();
                }
            }
        } else {
            response.setHeader(HEADER_TRACE_ID, traceId);
            try {
                filterChain.doFilter(request, response);
            } finally {
                try {
                    finalizeAndStore(request, response.getStatus(), context);
                } finally {
                    StudioTraceContextHolder.clear();
                }
            }
        }
    }

    private ApiTraceRecord finalizeAndStore(
            HttpServletRequest request,
            int status,
            StudioTraceContext context
    ) {
        double requestDurationMs = NPlusOneAnalyzer.round2((System.nanoTime() - context.getStartNanos()) / 1_000_000.0);
        ApiStudioProperties.SqlProfiler sqlCfg = properties.getSqlProfiler();
        NPlusOneAnalyzer.AnalysisResult analysis = NPlusOneAnalyzer.analyze(
                context.snapshotEvents(),
                sqlCfg.getNPlusOneThreshold(),
                sqlCfg.getSlowQueryMs()
        );
        ApiTraceRecord record = new ApiTraceRecord(
                context.getTraceId(),
                request.getMethod(),
                request.getRequestURI(),
                request.getQueryString(),
                status,
                requestDurationMs,
                context.getStartedAt().toString(),
                analysis.queries().size(),
                analysis.totalSqlMs(),
                analysis.slowQueryCount(),
                analysis.nPlusOneDetected(),
                analysis.findings(),
                analysis.queries()
        );
        traceStore.record(record);
        return record;
    }

    private String resolveTraceId(String raw) {
        if (raw != null) {
            String trimmed = raw.trim();
            if (SAFE_TRACE_ID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return "tr-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
