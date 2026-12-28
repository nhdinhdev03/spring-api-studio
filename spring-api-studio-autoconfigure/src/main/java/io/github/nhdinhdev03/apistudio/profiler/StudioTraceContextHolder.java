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
        if (context == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(context);
        }
    }

    /**
     * Replaces the current thread-local context and returns the previous one (removing when {@code next} is null).
     */
    public static StudioTraceContext swap(StudioTraceContext next) {
        StudioTraceContext previous = CURRENT.get();
        if (next == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(next);
        }
        return previous;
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
