package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

/**
 * Runtime metadata exposed by /internal/info to bootstrap the Studio UI.
 */
public record StudioInfoResponse(
        String title,
        String path,
        String openApiPath,
        String appName,
        String springBootVersion,
        String javaVersion,
        List<String> activeProfiles,
        boolean sqlProfilerEnabled,
        boolean dataSourceDetected,
        int nPlusOneThreshold,
        long slowQueryMs,
        boolean traceAllRequests
) {
}
