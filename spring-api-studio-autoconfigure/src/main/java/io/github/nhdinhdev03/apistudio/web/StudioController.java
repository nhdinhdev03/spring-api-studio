package io.github.nhdinhdev03.apistudio.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.github.nhdinhdev03.apistudio.introspect.StudioEndpointIntrospector;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.StudioInfoResponse;
import io.github.nhdinhdev03.apistudio.model.StudioScenario;
import io.github.nhdinhdev03.apistudio.model.TraceComparison;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceStore;
import org.springframework.boot.SpringBootVersion;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Serves the embedded Spring API Studio UI, allow-listed static assets, and internal inspection APIs.
 */
@RestController
@RequestMapping("${spring.api-studio.path:/api-studio}")
public class StudioController {

    private static final String RESOURCE_BASE = "META-INF/spring-api-studio/";

    private static final Map<String, String> ALLOWED_ASSETS = Map.of(
            "app.css", "text/css;charset=UTF-8",
            "app.js", "application/javascript;charset=UTF-8",
            "favicon.svg", "image/svg+xml"
    );

    private final ApiStudioProperties properties;
    private final StudioEndpointIntrospector introspector;
    private final StudioTraceStore traceStore;
    private final Environment environment;
    private final ObjectMapper objectMapper;
    private final boolean dataSourceDetected;
    private final List<StudioScenario> extraScenarios;

    public StudioController(
            ApiStudioProperties properties,
            StudioEndpointIntrospector introspector,
            StudioTraceStore traceStore,
            Environment environment,
            ObjectMapper objectMapper,
            boolean dataSourceDetected,
            List<StudioScenario> extraScenarios
    ) {
        this.properties = properties;
        this.introspector = introspector;
        this.traceStore = traceStore;
        this.environment = environment;
        this.objectMapper = objectMapper;
        this.dataSourceDetected = dataSourceDetected;
        this.extraScenarios = extraScenarios == null ? List.of() : List.copyOf(extraScenarios);
    }

    @GetMapping(value = {"", "/"}, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> index() throws IOException {
        String template = readClasspathText(RESOURCE_BASE + "index.html");
        String basePath = properties.normalizedPath();

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("title", properties.getTitle());
        config.put("basePath", basePath);
        config.put("openApiPath", properties.normalizedOpenApiPath());
        config.put("sqlProfilerEnabled", properties.getSqlProfiler().isEnabled() && dataSourceDetected);
        config.put("captureParameters", properties.getSqlProfiler().isCaptureParameters());
        config.put("nPlusOneThreshold", properties.getSqlProfiler().getNPlusOneThreshold());
        config.put("slowQueryMs", properties.getSqlProfiler().getSlowQueryMs());
        config.put("productionProfileWarning", isProductionProfile());

        String safeJson = objectMapper.writeValueAsString(config).replace("<", "\\u003c");
        String injection = "<script>window.__SPRING_API_STUDIO_CONFIG__=" + safeJson + ";</script>";

        String rendered = template
                .replace("{{STUDIO_TITLE}}", escapeHtml(properties.getTitle()))
                .replace("{{STUDIO_BASE_PATH}}", escapeHtml(basePath))
                .replace("</head>", injection + "\n</head>");

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .cacheControl(CacheControl.noCache())
                .body(rendered);
    }

    @GetMapping("/assets/{file}")
    public ResponseEntity<byte[]> asset(@PathVariable String file) throws IOException {
        String contentType = ALLOWED_ASSETS.get(file);
        if (contentType == null) {
            return ResponseEntity.notFound().build();
        }
        ClassPathResource resource = new ClassPathResource(RESOURCE_BASE + file);
        if (!resource.exists()) {
            return ResponseEntity.notFound().build();
        }
        try (InputStream is = resource.getInputStream()) {
            byte[] bytes = StreamUtils.copyToByteArray(is);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                    .body(bytes);
        }
    }

    @GetMapping("/internal/info")
    public StudioInfoResponse info() {
        String appName = environment.getProperty("spring.application.name", "spring-boot-app");
        String bootVer = SpringBootVersion.getVersion();
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        return new StudioInfoResponse(
                properties.getTitle(),
                properties.normalizedPath(),
                properties.normalizedOpenApiPath(),
                appName,
                bootVer == null ? "3.x" : bootVer,
                System.getProperty("java.version"),
                profiles,
                isProductionProfile(),
                properties.getSqlProfiler().isEnabled(),
                properties.getSqlProfiler().isCaptureParameters(),
                dataSourceDetected,
                properties.getSqlProfiler().getNPlusOneThreshold(),
                properties.getSqlProfiler().getSlowQueryMs(),
                properties.isTraceAllRequests()
        );
    }

    @GetMapping("/internal/endpoints")
    public List<EndpointInfo> endpoints() {
        return introspector.discoverEndpoints();
    }

    @GetMapping("/internal/scenarios")
    public List<StudioScenario> scenarios() {
        List<StudioScenario> combined = new ArrayList<>(extraScenarios);
        for (ApiStudioProperties.ScenarioConfig cfg : properties.getScenarios()) {
            List<StudioScenario.StudioScenarioStep> steps = cfg.getSteps().stream()
                    .map(s -> new StudioScenario.StudioScenarioStep(
                            s.getLabel(),
                            s.getMethod(),
                            s.getPath(),
                            s.getBody(),
                            s.isUseAuth(),
                            s.getExpected()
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
        return combined;
    }

    @GetMapping("/internal/traces")
    public List<ApiTraceRecord> listTraces(@RequestParam(defaultValue = "50") int limit) {
        return traceStore.listRecent(limit);
    }

    @GetMapping("/internal/traces/compare")
    public ResponseEntity<TraceComparison> compareTraces(
            @RequestParam String baseline,
            @RequestParam String candidate
    ) {
        Optional<ApiTraceRecord> baseOpt = traceStore.findById(baseline);
        Optional<ApiTraceRecord> candOpt = traceStore.findById(candidate);
        if (baseOpt.isEmpty() || candOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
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
        return ResponseEntity.ok(new TraceComparison(
                b, c, sqlDelta, reductionPct, sqlTimeDelta, durationDelta, resolved
        ));
    }

    @GetMapping("/internal/traces/{traceId}")
    public ResponseEntity<ApiTraceRecord> getTrace(@PathVariable String traceId) {
        return traceStore.findById(traceId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    @DeleteMapping("/internal/traces")
    public ResponseEntity<Void> clearTraces() {
        traceStore.clear();
        return ResponseEntity.noContent().build();
    }

    private boolean isProductionProfile() {
        for (String profile : environment.getActiveProfiles()) {
            String p = profile.trim().toLowerCase(Locale.ROOT);
            if ("prod".equals(p) || "production".equals(p)) {
                return true;
            }
        }
        return false;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private String readClasspathText(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        try (InputStream is = resource.getInputStream()) {
            return StreamUtils.copyToString(is, StandardCharsets.UTF_8);
        }
    }

    private String escapeHtml(String value) {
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
