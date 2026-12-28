package io.github.nhdinhdev03.apistudio.model;

import java.util.List;
import java.util.Map;

/**
 * Guided hands-on API practice scenario shown in the Studio Labs drawer.
 */
public record StudioScenario(
        String id,
        String title,
        String category,
        String difficulty,
        String description,
        List<StudioScenarioStep> steps
) {
    /**
     * Declarative verification assertions evaluated by the Studio Labs runner.
     */
    public record StepAssertions(
            Integer status,
            Integer maxSqlCount,
            Boolean expectNPlusOne,
            Boolean expectSlowQuery,
            Boolean expectDuplicateQuery,
            Long maxLatencyMs,
            String bodyContains
    ) {
    }

    public record StudioScenarioStep(
            String label,
            String method,
            String path,
            String body,
            boolean useAuth,
            String expected,
            StepAssertions assertions,
            Map<String, String> captureVars
    ) {
        /**
         * Backward-compatible constructor defaulting assertions to null and captureVars to empty.
         */
        public StudioScenarioStep(
                String label,
                String method,
                String path,
                String body,
                boolean useAuth,
                String expected
        ) {
            this(label, method, path, body, useAuth, expected, null, Map.of());
        }
    }
}
