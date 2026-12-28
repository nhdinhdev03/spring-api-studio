package io.github.nhdinhdev03.apistudio.autoconfigure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.StudioInfoResponse;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = ApiStudioContextPathIntegrationTest.ContextPathApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "server.servlet.context-path=/shop",
                "spring.api-studio.trace-all-requests=true",
                "spring.datasource.url=jdbc:h2:mem:ctxpathtest;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa"
        }
)
class ApiStudioContextPathIntegrationTest {

    private static final Pattern CONFIG_SCRIPT_PATTERN = Pattern.compile(
            "<script\\s+id=\"studio-config\"\\s+type=\"application/json\">(.*?)</script>",
            Pattern.DOTALL
    );

    @SpringBootApplication
    static class ContextPathApp {
        @RestController
        static class PingController {
            @GetMapping("/sample/ping")
            public String ping() {
                return "pong";
            }
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void injectsContextPathInUiAndExcludesStudioPollingFromTraces() throws Exception {
        ResponseEntity<String> ui = restTemplate.getForEntity("/api-studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        String html = ui.getBody();
        assertThat(html).isNotNull().contains("/shop/api-studio/assets/app.js?v=");

        Matcher m = CONFIG_SCRIPT_PATTERN.matcher(html);
        assertThat(m.find()).isTrue();
        JsonNode cfg = objectMapper.readTree(m.group(1));
        assertThat(cfg.get("contextPath").asText()).isEqualTo("/shop");
        assertThat(cfg.get("basePath").asText()).isEqualTo("/shop/api-studio");
        assertThat(cfg.get("openApiPath").asText()).isEqualTo("/shop/v3/api-docs");

        ResponseEntity<StudioInfoResponse> info = restTemplate.getForEntity(
                "/api-studio/internal/info", StudioInfoResponse.class
        );
        assertThat(info.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(info.getBody()).isNotNull();
        assertThat(info.getBody().contextPath()).isEqualTo("/shop");
        assertThat(info.getBody().basePath()).isEqualTo("/shop/api-studio");
        assertThat(info.getBody().openApiPath()).isEqualTo("/shop/v3/api-docs");

        // Verify Studio polling wasn't recorded into trace store.
        restTemplate.delete("/api-studio/internal/traces");
        restTemplate.getForEntity("/api-studio/internal/info", StudioInfoResponse.class);
        restTemplate.getForEntity("/api-studio/internal/endpoints", String.class);

        ResponseEntity<List<ApiTraceRecord>> tracesAfterPolling = restTemplate.exchange(
                "/api-studio/internal/traces",
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<>() {}
        );
        assertThat(tracesAfterPolling.getBody()).isEmpty();

        // App request under /shop IS recorded.
        HttpHeaders headers = new HttpHeaders();
        headers.set(StudioTraceFilter.HEADER_TRACE, "shop-ping-1");
        ResponseEntity<String> ping = restTemplate.exchange(
                "/sample/ping", HttpMethod.GET, new HttpEntity<>(headers), String.class
        );
        assertThat(ping.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ping.getBody()).isEqualTo("pong");

        ResponseEntity<ApiTraceRecord> trace = restTemplate.getForEntity(
                "/api-studio/internal/traces/shop-ping-1", ApiTraceRecord.class
        );
        assertThat(trace.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(trace.getBody()).isNotNull();
        assertThat(trace.getBody().path()).isEqualTo("/shop/sample/ping");
    }
}
