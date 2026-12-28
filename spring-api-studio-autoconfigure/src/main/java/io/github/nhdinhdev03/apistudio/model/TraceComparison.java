package io.github.nhdinhdev03.apistudio.model;

/**
 * Side-by-side comparison metrics between two captured API traces.
 */
public record TraceComparison(
        ApiTraceRecord baseline,
        ApiTraceRecord candidate,
        int sqlCountDelta,
        double sqlCountReductionPct,
        double sqlTimeDeltaMs,
        double durationDeltaMs,
        boolean nPlusOneResolved,
        boolean nPlusOneRegressed
) {
    /**
     * Backward-compatible constructor defaulting {@code nPlusOneRegressed} to false.
     */
    public TraceComparison(
            ApiTraceRecord baseline,
            ApiTraceRecord candidate,
            int sqlCountDelta,
            double sqlCountReductionPct,
            double sqlTimeDeltaMs,
            double durationDeltaMs,
            boolean nPlusOneResolved
    ) {
        this(
                baseline,
                candidate,
                sqlCountDelta,
                sqlCountReductionPct,
                sqlTimeDeltaMs,
                durationDeltaMs,
                nPlusOneResolved,
                false
        );
    }
}
