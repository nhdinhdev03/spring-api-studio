package io.github.nhdinhdev03.apistudio.introspect;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.ParamInfo;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StudioEndpointIntrospectorTest {

    enum Priority { HIGH, LOW }

    static class BaseDto {
        private UUID traceKey;
        @JsonIgnore
        private String internalSecret;

        public UUID getTraceKey() {
            return traceKey;
        }

        public String getInternalSecret() {
            return internalSecret;
        }
    }

    static class ChildDto extends BaseDto {
        @JsonProperty("created_at")
        private LocalDateTime createdAt;
        private Priority priority;
        private Optional<String> email;
        private String password;
        private ChildDto self;

        public LocalDateTime getCreatedAt() {
            return createdAt;
        }

        public Priority getPriority() {
            return priority;
        }

        public Optional<String> getEmail() {
            return email;
        }

        public String getPassword() {
            return password;
        }

        public ChildDto getSelf() {
            return self;
        }
    }

    static class FilterQuery {
        private String status;
        @JsonProperty("min_age")
        private Integer minAge;
        @JsonIgnore
        private String ignored;

        public String getStatus() {
            return status;
        }

        public Integer getMinAge() {
            return minAge;
        }

        public String getIgnored() {
            return ignored;
        }
    }

    @RestController
    @RequestMapping("/api/sample")
    static class SampleIntrospectController {

        @GetMapping("/{orderId}")
        public String find(
                @PathVariable UUID orderId,
                @RequestParam String search,
                @RequestParam(defaultValue = "10") int limit,
                @RequestParam Optional<Priority> priority,
                @RequestHeader("X-Tenant-Id") String tenantId,
                @RequestHeader(value = "X-Trace-Note", required = false) Optional<String> traceNote,
                @ModelAttribute FilterQuery filter,
                Pageable pageable,
                Sort sort
        ) {
            return "ok";
        }

        @PostMapping
        public String create(@RequestBody ChildDto body) {
            return "created";
        }

        @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        public String upload(@RequestParam("file") MultipartFile file) {
            return "uploaded";
        }
    }

    @RestController
    @RequestMapping("/api/extra")
    static class ExtraController {
        @GetMapping("/ping")
        public String ping() {
            return "pong";
        }
    }

    private ObjectMapper mapper() {
        ObjectMapper om = new ObjectMapper();
        om.registerModule(new JavaTimeModule());
        return om;
    }

    @Test
    void returnsEmptyListWhenHandlerMappingIsNull() {
        StudioEndpointIntrospector introspector = new StudioEndpointIntrospector(null, mapper());
        assertThat(introspector.discoverEndpoints()).isEmpty();
        assertThat(introspector.discoverEndpoints(true)).isEmpty();
    }

    @Test
    void discoversParamsHeadersPageableModelAttributeMultipartAndValidSampleBody() throws Exception {
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        SampleIntrospectController controller = new SampleIntrospectController();
        register(mapping, controller, "find", "/api/sample/{orderId}", RequestMethod.GET,
                UUID.class, String.class, int.class, Optional.class, String.class, Optional.class,
                FilterQuery.class, Pageable.class, Sort.class);
        register(mapping, controller, "create", "/api/sample", RequestMethod.POST, ChildDto.class);
        register(mapping, controller, "upload", "/api/sample/upload", RequestMethod.POST, MultipartFile.class);

        ObjectMapper objectMapper = mapper();
        StudioEndpointIntrospector introspector = new StudioEndpointIntrospector(mapping, objectMapper);
        List<EndpointInfo> endpoints = introspector.discoverEndpoints();
        assertThat(endpoints).hasSize(3);

        EndpointInfo getEp = endpoints.stream().filter(e -> e.method().equals("GET")).findFirst().orElseThrow();
        assertThat(getEp.pathParams()).extracting(ParamInfo::name).containsExactly("orderId");
        assertThat(getEp.pathParams().get(0).type()).isEqualTo("UUID");
        assertThat(getEp.pathParams().get(0).sampleValue()).matches("[0-9a-f-]{36}");

        assertThat(getEp.queryParams()).extracting(ParamInfo::name)
                .contains("search", "limit", "priority", "status", "min_age", "page", "size", "sort")
                .doesNotContain("ignored");
        assertThat(findParam(getEp.queryParams(), "search").required()).isTrue();
        assertThat(findParam(getEp.queryParams(), "limit").required()).isFalse();
        assertThat(findParam(getEp.queryParams(), "priority").required()).isFalse();
        assertThat(findParam(getEp.queryParams(), "priority").sampleValue()).isEqualTo("HIGH");

        assertThat(getEp.headerParams()).extracting(ParamInfo::name)
                .containsExactly("X-Tenant-Id", "X-Trace-Note");
        assertThat(findParam(getEp.headerParams(), "X-Tenant-Id").required()).isTrue();
        assertThat(findParam(getEp.headerParams(), "X-Trace-Note").required()).isFalse();

        EndpointInfo postEp = endpoints.stream().filter(e -> e.path().equals("/api/sample")).findFirst().orElseThrow();
        assertThat(postEp.multipart()).isFalse();
        assertThat(postEp.consumes()).isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        assertThat(postEp.sampleRequestBody())
                .isNotNull()
                .doesNotContain("internalSecret")
                .doesNotContain("alex@springstudio.dev")
                .doesNotContain("studio123");

        JsonNode json = objectMapper.readTree(postEp.sampleRequestBody());
        assertThat(json.has("traceKey")).isTrue();
        assertThat(json.has("created_at")).isTrue();
        assertThat(json.get("created_at").asText()).doesNotEndWith("Z");
        // Parses cleanly into LocalDateTime using Jackson JavaTimeModule
        LocalDateTime parsed = objectMapper.readValue(json.get("created_at").toString(), LocalDateTime.class);
        assertThat(parsed).isNotNull();
        assertThat(json.get("priority").asText()).isEqualTo("HIGH");
        assertThat(json.has("self")).isTrue();
        assertThat(json.get("self").isObject()).isTrue();

        EndpointInfo uploadEp = endpoints.stream().filter(e -> e.path().equals("/api/sample/upload")).findFirst().orElseThrow();
        assertThat(uploadEp.multipart()).isTrue();
        assertThat(uploadEp.consumes()).isEqualTo(MediaType.MULTIPART_FORM_DATA_VALUE);
        assertThat(uploadEp.sampleRequestBody()).isNull();
    }

    @Test
    void cachesDiscoveredEndpointsUntilForceRefresh() throws Exception {
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        SampleIntrospectController first = new SampleIntrospectController();
        register(mapping, first, "create", "/api/sample", RequestMethod.POST, ChildDto.class);

        StudioEndpointIntrospector introspector = new StudioEndpointIntrospector(mapping, mapper());
        List<EndpointInfo> initial = introspector.discoverEndpoints();
        assertThat(initial).hasSize(1);

        register(mapping, new ExtraController(), "ping", "/api/extra/ping", RequestMethod.GET);
        assertThat(introspector.discoverEndpoints()).hasSize(1);
        assertThat(introspector.discoverEndpoints(true)).hasSize(2);
    }

    private void register(
            RequestMappingHandlerMapping mapping,
            Object handler,
            String methodName,
            String path,
            RequestMethod method,
            Class<?>... paramTypes
    ) throws Exception {
        Method m = handler.getClass().getMethod(methodName, paramTypes);
        RequestMappingInfo info = RequestMappingInfo.paths(path).methods(method).build();
        mapping.registerMapping(info, handler, m);
    }

    private ParamInfo findParam(List<ParamInfo> params, String name) {
        return params.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }
}
