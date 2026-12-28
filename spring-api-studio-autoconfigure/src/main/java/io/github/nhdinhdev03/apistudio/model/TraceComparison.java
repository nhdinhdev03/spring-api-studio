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
        boolean nPlusOneResolved
) {
}
