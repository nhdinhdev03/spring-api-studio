package io.github.nhdinhdev03.apistudio.profiler;

/**
 * Thread-local holder for the active request's SQL profiling trace context.
 */
public final class StudioTraceContextHolder {

    private static final ThreadLocal<StudioTraceContext> CURRENT = new ThreadLocal<>();

    private StudioTraceContextHolder() {
    }

    public static StudioTraceContext get() {
        return CURRENT.get();
    }

    public static void set(StudioTraceContext context) {
        CURRENT.set(context);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static void recordSql(String sql, long durationNanos) {
        StudioTraceContext ctx = CURRENT.get();
        if (ctx != null) {
            ctx.recordSql(sql, durationNanos);
        }
    }
}
