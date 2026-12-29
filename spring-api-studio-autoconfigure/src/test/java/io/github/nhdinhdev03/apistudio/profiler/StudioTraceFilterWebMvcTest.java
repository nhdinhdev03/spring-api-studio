package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StudioTraceFilterWebMvcTest {

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    @Test
    void excludesStudioPathUnderContextPathAndConfiguredExcludePatterns() throws Exception {
        ApiStudioProperties props = new ApiStudioProperties();
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter filter = new StudioTraceFilter(props, store);

        MockHttpServletRequest studioReq = new MockHttpServletRequest("GET", "/shop/api-studio/internal/traces");
        studioReq.setContextPath("/shop");
        studioReq.addHeader(StudioTraceFilter.HEADER_TRACE, "should-ignore-studio");
        filter.doFilter(studioReq, new MockHttpServletResponse(), new MockFilterChain());

        MockHttpServletRequest actuatorReq = new MockHttpServletRequest("GET", "/shop/actuator/health");
        actuatorReq.setContextPath("/shop");
        actuatorReq.addHeader(StudioTraceFilter.HEADER_TRACE, "should-ignore-actuator");
        filter.doFilter(actuatorReq, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(store.listRecent(10)).isEmpty();
    }

    @Test
    void generatesUniqueTraceIdsForTruthyHeaderValuesAndSanitizesUnsafeIds() throws Exception {
        ApiStudioProperties props = new ApiStudioProperties();
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter filter = new StudioTraceFilter(props, store);

        String[] values = {"true", "1", "yes", "on", "bad/id with spaces"};
        String previousId = null;
        for (String val : values) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/items");
            req.addHeader(StudioTraceFilter.HEADER_TRACE, val);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());

            String id = res.getHeader(StudioTraceFilter.HEADER_TRACE_ID);
            assertThat(id).startsWith("tr-").isNotEqualTo(previousId);
            assertThat(store.findById(id)).isPresent();
            previousId = id;
        }
    }

    @Test
    void passesThroughLargeResponseAndSseWithoutBufferingErrors() throws Exception {
        ApiStudioProperties props = new ApiStudioProperties();
        props.setMaxResponseBufferBytes(1024);
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter filter = new StudioTraceFilter(props, store);

        byte[] bigPayload = "x".repeat(1_200_000).getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest largeReq = new MockHttpServletRequest("GET", "/api/large");
        largeReq.addHeader(StudioTraceFilter.HEADER_TRACE, "large-resp");
        MockHttpServletResponse largeRes = new MockHttpServletResponse();
        filter.doFilter(largeReq, largeRes, (req, res) -> {
            res.setContentType("application/octet-stream");
            res.getOutputStream().write(bigPayload);
            res.getOutputStream().flush();
        });
        assertThat(largeRes.getContentAsByteArray()).hasSize(bigPayload.length);
        assertThat(store.findById("large-resp")).isPresent();

        MockHttpServletRequest sseReq = new MockHttpServletRequest("GET", "/api/events");
        sseReq.addHeader(StudioTraceFilter.HEADER_TRACE, "sse-req");
        sseReq.addHeader("Accept", "text/event-stream");
        MockHttpServletResponse sseRes = new MockHttpServletResponse();
        filter.doFilter(sseReq, sseRes, (req, res) -> {
            res.setContentType("text/event-stream");
            res.getWriter().write("data: hello\n\n");
        });
        assertThat(sseRes.getContentAsString()).isEqualTo("data: hello\n\n");
        assertThat(store.findById("sse-req")).isPresent();
    }

    @Test
    void recordsFailedFiveHundredOnUncaughtExceptionAndCleansThreadLocal() {
        ApiStudioProperties props = new ApiStudioProperties();
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter filter = new StudioTraceFilter(props, store);

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/boom");
        req.addHeader(StudioTraceFilter.HEADER_TRACE, "boom-trace");
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(req, res, (r, s) -> {
            StudioTraceContextHolder.recordSql("SELECT 1", 500_000L);
            throw new ServletException("boom");
        })).isInstanceOf(ServletException.class);

        assertThat(StudioTraceContextHolder.get()).isNull();
        ApiTraceRecord trace = store.findById("boom-trace").orElseThrow();
        assertThat(trace.status()).isEqualTo(500);
        assertThat(trace.failed()).isTrue();
        assertThat(trace.sqlCount()).isEqualTo(1);
    }

    @Test
    void suppressesMetricHeadersOnAuthFailuresWhenConfigured() throws Exception {
        ApiStudioProperties suppressProps = new ApiStudioProperties();
        suppressProps.setSuppressHeadersOnAuthFailure(true);
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter suppressFilter = new StudioTraceFilter(suppressProps, store);

        for (int authStatus : new int[]{401, 403}) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/secret");
            req.addHeader(StudioTraceFilter.HEADER_TRACE, "auth-" + authStatus);
            MockHttpServletResponse res = new MockHttpServletResponse();
            suppressFilter.doFilter(req, res, (r, s) -> ((HttpServletResponse) s).setStatus(authStatus));
            assertThat(res.getHeader(StudioTraceFilter.HEADER_SQL_COUNT)).isNull();
            assertThat(res.getHeader(StudioTraceFilter.HEADER_DURATION_MS)).isNull();
            assertThat(res.getHeader(StudioTraceFilter.HEADER_N_PLUS_ONE)).isNull();
        }

        ApiStudioProperties exposeProps = new ApiStudioProperties();
        exposeProps.setSuppressHeadersOnAuthFailure(false);
        StudioTraceFilter exposeFilter = new StudioTraceFilter(exposeProps, store);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/secret");
        req.addHeader(StudioTraceFilter.HEADER_TRACE, "auth-exposed");
        MockHttpServletResponse res = new MockHttpServletResponse();
        exposeFilter.doFilter(req, res, (r, s) -> ((HttpServletResponse) s).setStatus(403));
        assertThat(res.getHeader(StudioTraceFilter.HEADER_SQL_COUNT)).isEqualTo("0");
    }

    @Test
    void propagatesContextAcrossThreadsViaTaskDecoratorAndRestoresPrevious() throws Exception {
        StudioTraceTaskDecorator decorator = new StudioTraceTaskDecorator();
        StudioTraceContext parent = new StudioTraceContext("async-parent");
        StudioTraceContextHolder.set(parent);

        Runnable decorated = decorator.decorate(() -> StudioTraceContextHolder.recordSql("SELECT 42", 200_000L));
        StudioTraceContextHolder.clear();

        AtomicReference<StudioTraceContext> workerAfter = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            StudioTraceContext existing = new StudioTraceContext("worker-existing");
            StudioTraceContextHolder.set(existing);
            decorated.run();
            workerAfter.set(StudioTraceContextHolder.get());
            StudioTraceContextHolder.clear();
        });
        worker.start();
        worker.join(5000);

        assertThat(parent.snapshotEvents()).hasSize(1);
        assertThat(workerAfter.get().getTraceId()).isEqualTo("worker-existing");
    }

    @Test
    void finalizesAsyncServletRequestViaAsyncListener() throws Exception {
        ApiStudioProperties props = new ApiStudioProperties();
        StudioTraceStore store = new StudioTraceStore(20);
        StudioTraceFilter filter = new StudioTraceFilter(props, store);

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/async");
        req.setAsyncSupported(true);
        req.addHeader(StudioTraceFilter.HEADER_TRACE, "async-listener-trace");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, (r, s) -> {
            StudioTraceContextHolder.recordSql("SELECT 1", 100_000L);
            req.startAsync(r, s);
        });

        assertThat(StudioTraceContextHolder.get()).isNull();
        assertThat(store.findById("async-listener-trace")).isEmpty();

        AsyncContext asyncCtx = req.getAsyncContext();
        assertThat(asyncCtx).isNotNull();
        res.setStatus(200);
        asyncCtx.complete();

        // Trigger listeners directly in case MockAsyncContext.complete() doesn't fire them automatically.
        if (store.findById("async-listener-trace").isEmpty()
                && asyncCtx instanceof MockAsyncContext mockAsync) {
            for (AsyncListener listener : mockAsync.getListeners()) {
                listener.onComplete(new AsyncEvent(asyncCtx));
            }
        }

        ApiTraceRecord stored = store.findById("async-listener-trace").orElseThrow();
        assertThat(stored.status()).isEqualTo(200);
        assertThat(stored.sqlCount()).isEqualTo(1);
    }
}
