package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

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
    public record StudioScenarioStep(
            String label,
            String method,
            String path,
            String body,
            boolean useAuth,
            String expected
    ) {
    }
}
