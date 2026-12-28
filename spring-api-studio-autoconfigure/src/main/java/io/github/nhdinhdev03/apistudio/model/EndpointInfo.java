package io.github.nhdinhdev03.apistudio.model;

import java.util.List;

/**
 * Endpoint metadata discovered via Spring MVC RequestMappingHandlerMapping.
 */
public record EndpointInfo(
        String id,
        String tag,
        String method,
        String path,
        String summary,
        String handlerClass,
        String handlerMethod,
        boolean requiresAuth,
        List<ParamInfo> pathParams,
        List<ParamInfo> queryParams,
        String sampleRequestBody,
        List<ParamInfo> headerParams,
        boolean multipart,
        String consumes
) {
    /**
     * Backward-compatible constructor defaulting headerParams, multipart, and consumes.
     */
    public EndpointInfo(
            String id,
            String tag,
            String method,
            String path,
            String summary,
            String handlerClass,
            String handlerMethod,
            boolean requiresAuth,
            List<ParamInfo> pathParams,
            List<ParamInfo> queryParams,
            String sampleRequestBody
    ) {
        this(
                id,
                tag,
                method,
                path,
                summary,
                handlerClass,
                handlerMethod,
                requiresAuth,
                pathParams,
                queryParams,
                sampleRequestBody,
                List.of(),
                false,
                null
        );
    }
}
