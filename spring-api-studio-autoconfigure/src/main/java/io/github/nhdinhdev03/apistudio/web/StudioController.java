package io.github.nhdinhdev03.apistudio.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.SqlExplainResult;
import io.github.nhdinhdev03.apistudio.model.StudioInfoResponse;
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.TraceComparison;
import io.github.nhdinhdev03.apistudio.profiler.SqlExplainService;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves the embedded Spring API Studio UI, content-hashed static assets, and internal inspection APIs.
 * Routes are registered programmatically via {@link #registerRoutes(RequestMappingHandlerMapping)} so normalized
 * paths always bind cleanly without SpEL evaluation caveats in {@code @RequestMapping}.
 */
public class StudioController {

    private static final String RESOURCE_BASE = "META-INF/spring-api-studio/";

    private static final String CSP_HEADER =
            "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                    + "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; "
                    + "base-uri 'self'; object-src 'none'";

    private static final Map<String, String> ALLOWED_ASSETS = Map.of(
            "app.css", "text/css;charset=UTF-8",
            "app.js", "application/javascript;charset=UTF-8",
            "favicon.svg", "image/svg+xml"
    );

    private static final Pattern TEMPLATE_TOKEN_PATTERN = Pattern.compile(
            "\\{\\{STUDIO_BASE_PATH\\}\\}/assets/(app\\.css|app\\.js|favicon\\.svg)"
                    + "|\\{\\{(STUDIO_TITLE|STUDIO_BASE_PATH|STUDIO_CONFIG_JSON)\\}\\}"
    );

    private record CachedAsset(byte[] bytes, MediaType mediaType, String hash, String etag) {
    }

    private final ApiStudioProperties properties;
    private final StudioEndpointIntrospector introspector;
    private final StudioTraceStore traceStore;
    private final Environment environment;
    private final ObjectMapper objectMapper;
    private final boolean dataSourceDetected;
    private final List<StudioScenario> extraScenarios;
    private final SqlExplainService explainService;

    private final String indexTemplate;
    private final Map<String, CachedAsset> cachedAssets;
    private final Set<RequestMappingHandlerMapping> registeredMappings =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /**
     * Backward-compatible constructor without {@link SqlExplainService}.
     */
    public StudioController(
            ApiStudioProperties properties,
            StudioEndpointIntrospector introspector,
            StudioTraceStore traceStore,
            Environment environment,
            ObjectMapper objectMapper,
            boolean dataSourceDetected,
            List<StudioScenario> extraScenarios
    ) {
        this(properties, introspector, traceStore, environment, objectMapper, dataSourceDetected, extraScenarios, null);
    }

    /**
     * Creates a controller preloading the HTML template and content-hashed static assets from the classpath.
     */
    public StudioController(
            ApiStudioProperties properties,
            StudioEndpointIntrospector introspector,
            StudioTraceStore traceStore,
            Environment environment,
            ObjectMapper objectMapper,
            boolean dataSourceDetected,
            List<StudioScenario> extraScenarios,
            SqlExplainService explainService
    ) {
        this.properties = properties;
        this.introspector = introspector;
        this.traceStore = traceStore;
        this.environment = environment;
        this.objectMapper = objectMapper;
        this.dataSourceDetected = dataSourceDetected;
        this.extraScenarios = extraScenarios == null ? List.of() : List.copyOf(extraScenarios);
        this.explainService = explainService;
        this.indexTemplate = preloadIndexTemplate();
        this.cachedAssets = preloadAssets();
    }

    /**
     * Registers all Studio UI, asset, and internal API routes under {@link ApiStudioProperties#normalizedPath()}.
     */
    public void registerRoutes(RequestMappingHandlerMapping mapping) {
        if (mapping == null) {
            return;
        }
        if (!registeredMappings.add(mapping)) {
            return;
        }

        String base = properties.normalizedPath();
        RequestMappingInfo.BuilderConfiguration options = buildOptions(mapping);

        register(mapping, options, new String[]{base, base + "/"}, RequestMethod.GET,
                new String[]{MediaType.TEXT_HTML_VALUE}, "index", HttpServletRequest.class);
        register(mapping, options, new String[]{base + "/assets/{file}"}, RequestMethod.GET,
                null, "asset", String.class, String.class, WebRequest.class);
        register(mapping, options, new String[]{base + "/internal/info"}, RequestMethod.GET,
                null, "info", HttpServletRequest.class);
        register(mapping, options, new String[]{base + "/internal/endpoints"}, RequestMethod.GET,
                null, "endpoints", boolean.class);
        register(mapping, options, new String[]{base + "/internal/scenarios"}, RequestMethod.GET,
                null, "scenarios");
        register(mapping, options, new String[]{base + "/internal/traces"}, RequestMethod.GET,
                null, "listTraces", int.class);
        register(mapping, options, new String[]{base + "/internal/traces/compare"}, RequestMethod.GET,
                null, "compareTraces", String.class, String.class);
        register(mapping, options, new String[]{base + "/internal/traces/{traceId}"}, RequestMethod.GET,
                null, "getTrace", String.class);
        register(mapping, options, new String[]{base + "/internal/traces"}, RequestMethod.DELETE,
                null, "clearTraces");
        register(mapping, options, new String[]{base + "/internal/traces/{traceId}/queries/{index}/explain"},
                RequestMethod.POST, null, "explainQuery", String.class, int.class);
    }

    public ResponseEntity<String> index(HttpServletRequest request) throws IOException {
        if (isProdBlocked()) {
            return prodBlockedResponse("Spring API Studio is disabled in production profiles.");
        }

        String contextPath = normalizeContextPath(request == null ? null : request.getContextPath());
        String studioPath = properties.normalizedPath();
        String basePath = contextPath + studioPath;
        String openApiPath = contextPath + properties.normalizedOpenApiPath();

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("title", properties.getTitle());
        config.put("contextPath", contextPath);
        config.put("studioPath", studioPath);
        config.put("basePath", basePath);
        config.put("openApiPath", openApiPath);
        config.put("sqlProfilerEnabled", properties.getSqlProfiler().isEnabled() && dataSourceDetected);
        config.put("captureParameters", properties.getSqlProfiler().isCaptureParameters());
        config.put("nPlusOneThreshold", properties.getSqlProfiler().getNPlusOneThreshold());
        config.put("duplicateQueryThreshold", properties.getSqlProfiler().getDuplicateQueryThreshold());
        config.put("largeResultThreshold", properties.getSqlProfiler().getLargeResultThreshold());
        config.put("slowQueryMs", properties.getSqlProfiler().getSlowQueryMs());
        config.put("explainEnabled", isExplainEnabled());
        config.put("productionProfileWarning", isBlockedProfile());

        String safeJson = escapeJsonForScriptTag(objectMapper.writeValueAsString(config));
        String rendered = renderIndex(basePath, properties.getTitle(), safeJson);

        HttpHeaders headers = securityHeaders();
        headers.setContentType(MediaType.parseMediaType("text/html;charset=UTF-8"));
        return new ResponseEntity<>(rendered, headers, HttpStatus.OK);
    }

    public ResponseEntity<byte[]> asset(
            @PathVariable("file") String file,
            @RequestParam(value = "v", required = false) String v,
            WebRequest webRequest
    ) {
        if (isProdBlocked()) {
            HttpHeaders headers = securityHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            return new ResponseEntity<>(
                    "{\"error\":\"Spring API Studio is disabled in production profiles.\"}".getBytes(StandardCharsets.UTF_8),
                    headers,
                    HttpStatus.FORBIDDEN
            );
        }

        CachedAsset cached = cachedAssets.get(file);
        if (cached == null) {
            return ResponseEntity.notFound()
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }

        if (webRequest != null && webRequest.checkNotModified(cached.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(cached.etag())
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }

        CacheControl cacheControl = (v != null && v.equals(cached.hash()))
                ? CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable()
                : CacheControl.noCache();

        return ResponseEntity.ok()
                .contentType(cached.mediaType())
                .eTag(cached.etag())
                .cacheControl(cacheControl)
                .header("X-Content-Type-Options", "nosniff")
                .body(cached.bytes());
    }

    public ResponseEntity<?> info(HttpServletRequest request) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }

        String contextPath = normalizeContextPath(request == null ? null : request.getContextPath());
        String studioPath = properties.normalizedPath();
        String basePath = contextPath + studioPath;
        String openApiPath = contextPath + properties.normalizedOpenApiPath();

        String appName = environment.getProperty("spring.application.name", "spring-boot-app");
        String bootVer = SpringBootVersion.getVersion();
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());

        StudioInfoResponse body = new StudioInfoResponse(
                properties.getTitle(),
                studioPath,
                openApiPath,
                appName,
                bootVer == null ? "3.x" : bootVer,
                System.getProperty("java.version"),
                profiles,
                isBlockedProfile(),
                properties.getSqlProfiler().isEnabled(),
                properties.getSqlProfiler().isCaptureParameters(),
                dataSourceDetected,
                properties.getSqlProfiler().getNPlusOneThreshold(),
                properties.getSqlProfiler().getSlowQueryMs(),
                properties.isTraceAllRequests(),
                contextPath,
                basePath,
                isExplainEnabled(),
                properties.getSqlProfiler().getDuplicateQueryThreshold(),
                properties.getSqlProfiler().getLargeResultThreshold()
        );
        return okJson(body);
    }

    public ResponseEntity<?> endpoints(@RequestParam(value = "refresh", defaultValue = "false") boolean refresh) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }
        List<EndpointInfo> discovered = introspector.discoverEndpoints(refresh);
        return okJson(discovered);
    }

    public ResponseEntity<?> scenarios() {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }

        List<StudioScenario> combined = new ArrayList<>(extraScenarios);
        for (ApiStudioProperties.ScenarioConfig cfg : properties.getScenarios()) {
            List<StudioScenario.StudioScenarioStep> steps = cfg.getSteps().stream()
                    .map(s -> new StudioScenario.StudioScenarioStep(
                            s.getLabel(),
                            s.getMethod(),
                            s.getPath(),
                            s.getBody(),
                            s.isUseAuth(),
                            s.getExpected(),
                            toStepAssertions(s.getAssertions()),
                            sanitizeCaptureVars(s.getCaptureVars())
                    ))
                    .toList();
            combined.add(new StudioScenario(
                    cfg.getId(),
                    cfg.getTitle(),
                    cfg.getCategory(),
                    cfg.getDifficulty(),
                    cfg.getDescription(),
                    steps
            ));
        }
        return okJson(combined);
    }

    public ResponseEntity<?> listTraces(@RequestParam(value = "limit", defaultValue = "50") int limit) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }
        return okJson(traceStore.listRecent(limit));
    }

    public ResponseEntity<?> compareTraces(
            @RequestParam("baseline") String baseline,
            @RequestParam("candidate") String candidate
    ) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }

        Optional<ApiTraceRecord> baseOpt = traceStore.findById(baseline);
        Optional<ApiTraceRecord> candOpt = traceStore.findById(candidate);
        if (baseOpt.isEmpty() || candOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .headers(securityHeaders())
                    .build();
        }

        ApiTraceRecord b = baseOpt.get();
        ApiTraceRecord c = candOpt.get();
        int sqlDelta = c.sqlCount() - b.sqlCount();
        double reductionPct = b.sqlCount() > 0
                ? round2(((b.sqlCount() - c.sqlCount()) * 100.0) / b.sqlCount())
                : 0.0;
        double sqlTimeDelta = round2(c.totalSqlMs() - b.totalSqlMs());
        double durationDelta = round2(c.durationMs() - b.durationMs());
        boolean resolved = b.nPlusOneDetected() && !c.nPlusOneDetected();
        boolean regressed = !b.nPlusOneDetected() && c.nPlusOneDetected();

        return okJson(new TraceComparison(
                b, c, sqlDelta, reductionPct, sqlTimeDelta, durationDelta, resolved, regressed
        ));
    }

    public ResponseEntity<?> getTrace(@PathVariable("traceId") String traceId) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }
        return traceStore.findById(traceId)
                .<ResponseEntity<?>>map(this::okJson)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .headers(securityHeaders())
                        .build());
    }

    public ResponseEntity<?> clearTraces() {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }
        traceStore.clear();
        return ResponseEntity.noContent()
                .headers(securityHeaders())
                .build();
    }

    public ResponseEntity<?> explainQuery(
            @PathVariable("traceId") String traceId,
            @PathVariable("index") int index
    ) {
        if (isProdBlocked()) {
            return prodBlockedJson();
        }
        if (explainService == null) {
            return errorJson(HttpStatus.FORBIDDEN, "SQL EXPLAIN is disabled or not configured.");
        }
        try {
            SqlExplainResult result = explainService.explain(traceId, index);
            return okJson(result);
        } catch (IllegalStateException | SecurityException ex) {
            return errorJson(HttpStatus.FORBIDDEN, ex.getMessage());
        } catch (NoSuchElementException ex) {
            return errorJson(HttpStatus.NOT_FOUND, ex.getMessage());
        } catch (IllegalArgumentException ex) {
            return errorJson(HttpStatus.BAD_REQUEST, ex.getMessage());
        }
    }

    private void register(
            RequestMappingHandlerMapping mapping,
            RequestMappingInfo.BuilderConfiguration options,
            String[] paths,
            RequestMethod method,
            String[] produces,
            String handlerName,
            Class<?>... paramTypes
    ) {
        RequestMappingInfo.Builder builder = RequestMappingInfo.paths(paths)
                .methods(method)
                .options(options);
        if (produces != null && produces.length > 0) {
            builder.produces(produces);
        }
        try {
            Method target = StudioController.class.getMethod(handlerName, paramTypes);
            mapping.registerMapping(builder.build(), this, target);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("Failed to register StudioController route: " + handlerName, ex);
        }
    }

    private RequestMappingInfo.BuilderConfiguration buildOptions(RequestMappingHandlerMapping mapping) {
        RequestMappingInfo.BuilderConfiguration options = new RequestMappingInfo.BuilderConfiguration();
        if (mapping.getPatternParser() != null) {
            options.setPatternParser(mapping.getPatternParser());
        } else if (mapping.getPathMatcher() != null) {
            options.setPathMatcher(mapping.getPathMatcher());
        }
        return options;
    }

    private String renderIndex(String basePath, String title, String safeConfigJson) {
        Matcher matcher = TEMPLATE_TOKEN_PATTERN.matcher(indexTemplate);
        StringBuilder sb = new StringBuilder(indexTemplate.length() + safeConfigJson.length() + 128);
        String escapedBase = escapeHtml(basePath);
        String escapedTitle = escapeHtml(title);

        while (matcher.find()) {
            String assetName = matcher.group(1);
            String token = matcher.group(2);
            String replacement;
            if (assetName != null) {
                CachedAsset cached = cachedAssets.get(assetName);
                String suffix = cached != null ? "?v=" + cached.hash() : "";
                replacement = escapedBase + "/assets/" + assetName + suffix;
            } else if ("STUDIO_TITLE".equals(token)) {
                replacement = escapedTitle;
            } else if ("STUDIO_BASE_PATH".equals(token)) {
                replacement = escapedBase;
            } else if ("STUDIO_CONFIG_JSON".equals(token)) {
                replacement = safeConfigJson;
            } else {
                replacement = matcher.group(0);
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private String preloadIndexTemplate() {
        ClassPathResource resource = new ClassPathResource(RESOURCE_BASE + "index.html");
        try (InputStream is = resource.getInputStream()) {
            return StreamUtils.copyToString(is, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to preload Studio index.html template", ex);
        }
    }

    private Map<String, CachedAsset> preloadAssets() {
        Map<String, CachedAsset> loaded = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : ALLOWED_ASSETS.entrySet()) {
            String file = entry.getKey();
            ClassPathResource resource = new ClassPathResource(RESOURCE_BASE + file);
            if (!resource.exists()) {
                continue;
            }
            try (InputStream is = resource.getInputStream()) {
                byte[] bytes = StreamUtils.copyToByteArray(is);
                String hash = sha256Prefix12(bytes);
                loaded.put(file, new CachedAsset(
                        bytes,
                        MediaType.parseMediaType(entry.getValue()),
                        hash,
                        "\"" + hash + "\""
                ));
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed to preload Studio asset: " + file, ex);
            }
        }
        return Map.copyOf(loaded);
    }

    private static String sha256Prefix12(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 digest unavailable", ex);
        }
    }

    private StudioScenario.StepAssertions toStepAssertions(ApiStudioProperties.StepAssertionsConfig cfg) {
        if (cfg == null) {
            return null;
        }
        return new StudioScenario.StepAssertions(
                cfg.getStatus(),
                cfg.getMaxSqlCount(),
                cfg.getExpectNPlusOne(),
                cfg.getExpectSlowQuery(),
                cfg.getExpectDuplicateQuery(),
                cfg.getMaxLatencyMs(),
                cfg.getBodyContains()
        );
    }

    private Map<String, String> sanitizeCaptureVars(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, String> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().isBlank()
                    && entry.getValue() != null && !entry.getValue().isBlank()) {
                cleaned.put(entry.getKey().trim(), entry.getValue().trim());
            }
        }
        return cleaned.isEmpty() ? Map.of() : Map.copyOf(cleaned);
    }

    private boolean isExplainEnabled() {
        return explainService != null && explainService.isEnabled();
    }

    private boolean isBlockedProfile() {
        return ApiStudioProperties.isBlockedProfile(
                environment.getActiveProfiles(),
                properties.getBlockedProfiles()
        );
    }

    private boolean isProdBlocked() {
        return isBlockedProfile() && !properties.isAllowInProduction();
    }

    private HttpHeaders securityHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Content-Security-Policy", CSP_HEADER);
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-Frame-Options", "DENY");
        headers.set("Referrer-Policy", "no-referrer");
        headers.setCacheControl(CacheControl.noStore());
        return headers;
    }

    private ResponseEntity<Object> okJson(Object body) {
        HttpHeaders headers = securityHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    private ResponseEntity<Map<String, String>> errorJson(HttpStatus status, String message) {
        HttpHeaders headers = securityHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String safe = (message == null || message.isBlank()) ? status.getReasonPhrase() : message;
        return new ResponseEntity<>(Map.of("error", safe), headers, status);
    }

    private ResponseEntity<Map<String, String>> prodBlockedJson() {
        return errorJson(HttpStatus.FORBIDDEN, "Spring API Studio is disabled in production profiles.");
    }

    private ResponseEntity<String> prodBlockedResponse(String message) {
        HttpHeaders headers = securityHeaders();
        headers.setContentType(MediaType.parseMediaType("text/plain;charset=UTF-8"));
        return new ResponseEntity<>(message, headers, HttpStatus.FORBIDDEN);
    }

    private static String normalizeContextPath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cp = raw.trim();
        if (!cp.startsWith("/")) {
            cp = "/" + cp;
        }
        while (cp.length() > 1 && cp.endsWith("/")) {
            cp = cp.substring(0, cp.length() - 1);
        }
        return "/".equals(cp) ? "" : cp;
    }

    private static String escapeJsonForScriptTag(String json) {
        return json
                .replace("<", "\\u003c")
                .replace(">", "\\u003e")
                .replace("&", "\\u0026")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
