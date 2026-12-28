package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Servlet filter that activates per-request SQL tracing when {@code X-Api-Studio-Trace} is sent
 * or when {@code spring.api-studio.trace-all-requests} is enabled.
 */
public class StudioTraceFilter extends OncePerRequestFilter {

    public static final String HEADER_TRACE = "X-Api-Studio-Trace";
    public static final String HEADER_TRACE_ID = "X-Api-Studio-Trace-Id";
    public static final String HEADER_DURATION_MS = "X-Api-Studio-Duration-Ms";
    public static final String HEADER_SQL_COUNT = "X-Api-Studio-Sql-Count";
    public static final String HEADER_SQL_TIME_MS = "X-Api-Studio-Sql-Time-Ms";
    public static final String HEADER_N_PLUS_ONE = "X-Api-Studio-NPlusOne";

    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> TRUTHY_VALUES = Set.of("1", "true", "yes", "on");

    private final ApiStudioProperties properties;
    private final StudioTraceStore traceStore;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public StudioTraceFilter(ApiStudioProperties properties, StudioTraceStore traceStore) {
        this.properties = properties;
        this.traceStore = traceStore;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return false;
        }
        String path = stripContextPath(uri, request.getContextPath());
        String basePath = properties.normalizedPath();
        if (!"/".equals(basePath) && (path.equals(basePath) || path.startsWith(basePath + "/"))) {
            return true;
        }
        for (String pattern : properties.getExcludePaths()) {
            if (pattern != null && !pattern.isBlank() && pathMatcher.match(pattern.trim(), path)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            filterChain.doFilter(request, response);
            return;
        }

        String requestedTrace = request.getHeader(HEADER_TRACE);
        boolean explicitTrace = requestedTrace != null && !requestedTrace.isBlank();
        if (!explicitTrace && !properties.isTraceAllRequests()) {
            filterChain.doFilter(request, response);
            return;
        }

        String traceId = resolveTraceId(requestedTrace);
        StudioTraceContext context = new StudioTraceContext(
                traceId,
                properties.getSqlProfiler().getMaxQueriesPerRequest()
        );
        StudioTraceContext previous = StudioTraceContextHolder.swap(context);

        response.setHeader(HEADER_TRACE_ID, traceId);

        boolean bypassBuffering = !explicitTrace || shouldBypassBuffering(request);
        BoundedStudioResponseWrapper wrapped = bypassBuffering
                ? null
                : new BoundedStudioResponseWrapper(response, properties.getMaxResponseBufferBytes());
        HttpServletResponse effectiveResponse = wrapped != null ? wrapped : response;

        boolean uncaughtException = false;
        boolean asyncStarted = false;
        AtomicBoolean finalized = new AtomicBoolean(false);

        try {
            filterChain.doFilter(request, effectiveResponse);
            asyncStarted = request.isAsyncStarted();
            if (asyncStarted) {
                if (wrapped != null) {
                    wrapped.switchToPassThrough();
                }
                attachAsyncListener(request, effectiveResponse, wrapped, context, explicitTrace, finalized);
            }
        } catch (Throwable t) {
            uncaughtException = true;
            throw t;
        } finally {
            try {
                if (!asyncStarted && finalized.compareAndSet(false, true)) {
                    int rawStatus = effectiveResponse.getStatus();
                    int finalStatus = uncaughtException
                            ? (rawStatus >= 400 ? rawStatus : HttpServletResponse.SC_INTERNAL_SERVER_ERROR)
                            : rawStatus;
                    boolean failed = uncaughtException || finalStatus >= 500;
                    ApiTraceRecord trace = finalizeAndStore(request, finalStatus, failed, context);
                    if (explicitTrace && !uncaughtException && !effectiveResponse.isCommitted()) {
                        applySummaryHeaders(effectiveResponse, trace);
                    }
                    if (wrapped != null && !uncaughtException) {
                        wrapped.copyBodyToResponse();
                    }
                }
            } finally {
                StudioTraceContextHolder.swap(previous);
            }
        }
    }

    private void attachAsyncListener(
            HttpServletRequest request,
            HttpServletResponse response,
            BoundedStudioResponseWrapper wrapped,
            StudioTraceContext context,
            boolean explicitTrace,
            AtomicBoolean finalized
    ) {
        AsyncContext asyncContext = request.getAsyncContext();
        asyncContext.addListener(new AsyncListener() {
            @Override
            public void onComplete(AsyncEvent event) throws IOException {
                if (finalized.compareAndSet(false, true)) {
                    int status = response.getStatus();
                    ApiTraceRecord trace = finalizeAndStore(request, status, status >= 500, context);
                    if (explicitTrace && !response.isCommitted()) {
                        applySummaryHeaders(response, trace);
                    }
                    if (wrapped != null) {
                        wrapped.copyBodyToResponse();
                    }
                }
            }

            @Override
            public void onTimeout(AsyncEvent event) {
                if (finalized.compareAndSet(false, true)) {
                    int rawStatus = response.getStatus();
                    int status = rawStatus >= 400 ? rawStatus : HttpServletResponse.SC_GATEWAY_TIMEOUT;
                    finalizeAndStore(request, status, true, context);
                }
            }

            @Override
            public void onError(AsyncEvent event) {
                if (finalized.compareAndSet(false, true)) {
                    int rawStatus = response.getStatus();
                    int status = rawStatus >= 400 ? rawStatus : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
                    finalizeAndStore(request, status, true, context);
                }
            }

            @Override
            public void onStartAsync(AsyncEvent event) {
                // Keep tracking the existing trace across async dispatches.
            }
        });
    }

    private void applySummaryHeaders(HttpServletResponse response, ApiTraceRecord trace) {
        int status = trace.status();
        if (properties.isSuppressHeadersOnAuthFailure()
                && (status == HttpServletResponse.SC_UNAUTHORIZED || status == HttpServletResponse.SC_FORBIDDEN)) {
            return;
        }
        response.setHeader(HEADER_TRACE_ID, trace.traceId());
        response.setHeader(HEADER_DURATION_MS, String.valueOf(trace.durationMs()));
        response.setHeader(HEADER_SQL_COUNT, String.valueOf(trace.sqlCount()));
        response.setHeader(HEADER_SQL_TIME_MS, String.valueOf(trace.totalSqlMs()));
        response.setHeader(HEADER_N_PLUS_ONE, String.valueOf(trace.nPlusOneDetected()));
    }

    private ApiTraceRecord finalizeAndStore(
            HttpServletRequest request,
            int status,
            boolean failed,
            StudioTraceContext context
    ) {
        double requestDurationMs = NPlusOneAnalyzer.round2((System.nanoTime() - context.getStartNanos()) / 1_000_000.0);
        ApiStudioProperties.SqlProfiler sqlCfg = properties.getSqlProfiler();
        NPlusOneAnalyzer.AnalysisResult analysis = NPlusOneAnalyzer.analyze(
                context.snapshotEvents(),
                sqlCfg.getNPlusOneThreshold(),
                sqlCfg.getDuplicateQueryThreshold(),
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
                analysis.queries(),
                analysis.duplicateQueryCount(),
                analysis.duplicateFindings(),
                context.getTotalExecutedSqlCount(),
                context.isSqlTruncated(),
                context.getTotalConnectionWaitMs(),
                context.getConnectionAcquisitions(),
                context.getTransactionCommits(),
                context.getTransactionRollbacks(),
                analysis.osivQueryCount(),
                failed
        );
        traceStore.record(record);
        return record;
    }

    private boolean shouldBypassBuffering(HttpServletRequest request) {
        if (properties.getMaxResponseBufferBytes() <= 0) {
            return true;
        }
        String accept = request.getHeader("Accept");
        if (accept != null && accept.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
            return true;
        }
        String upgrade = request.getHeader("Upgrade");
        return upgrade != null && upgrade.equalsIgnoreCase("websocket");
    }

    private String stripContextPath(String uri, String contextPath) {
        String path = (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath))
                ? uri.substring(contextPath.length())
                : uri;
        return path.isEmpty() ? "/" : path;
    }

    private String resolveTraceId(String raw) {
        if (raw != null) {
            String trimmed = raw.trim();
            if (!TRUTHY_VALUES.contains(trimmed.toLowerCase(Locale.ROOT))
                    && SAFE_TRACE_ID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return "tr-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
