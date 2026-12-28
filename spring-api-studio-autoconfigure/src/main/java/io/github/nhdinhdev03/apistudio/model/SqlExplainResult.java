package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

/**
 * Dialect-aware SQL execution plan returned by the opt-in explain endpoint.
 */
public record SqlExplainResult(
        String dialect,
        String format,
        String rawPlan,
        boolean fullTableScanDetected,
        List<String> warnings,
        Double estimatedCost,
        Long estimatedRows,
        double explainDurationMs
) {
}
