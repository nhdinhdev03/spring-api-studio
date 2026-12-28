package io.github.nhdinhdev03.apistudio.autoconfigure;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.StudioProxyMarker;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = ApiStudioCustomPathIntegrationTest.TestApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.api-studio.path=/dev/studio",
                "spring.api-studio.title=Custom Studio",
                "spring.datasource.url=jdbc:h2:mem:autoconfigtest;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.api-studio.sql-profiler.n-plus-one-threshold=3"
        }
)
class ApiStudioCustomPathIntegrationTest {

    @SpringBootApplication
    static class TestApp {

        @RestController
        @RequestMapping("/sample")
        static class SampleController {

            private final JdbcTemplate jdbcTemplate;

            SampleController(JdbcTemplate jdbcTemplate) {
                this.jdbcTemplate = jdbcTemplate;
                this.jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS items (id INT PRIMARY KEY, name VARCHAR(64))");
                this.jdbcTemplate.execute("MERGE INTO items KEY(id) VALUES (1, 'A'), (2, 'B'), (3, 'C')");
            }

            @GetMapping("/n1")
            public List<String> triggerNPlusOne() {
                List<Integer> ids = jdbcTemplate.queryForList("SELECT id FROM items ORDER BY id", Integer.class);
                return ids.stream()
                        .map(id -> jdbcTemplate.queryForObject("SELECT name FROM items WHERE id = ?", String.class, id))
                        .toList();
            }
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private DataSource dataSource;

    @Test
    void wrapsDataSourceAndServesCustomPathWithoutSpringdoc() {
        assertThat(dataSource).isInstanceOf(StudioProxyMarker.class);

        ResponseEntity<String> ui = restTemplate.getForEntity("/dev/studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody()).contains("__SPRING_API_STUDIO_CONFIG__").contains("Custom Studio");

        ResponseEntity<String> traversal = restTemplate.getForEntity("/dev/studio/assets/..%2F..%2Fapplication.yml", String.class);
        assertThat(traversal.getStatusCode()).isIn(HttpStatus.NOT_FOUND, HttpStatus.BAD_REQUEST);

        ResponseEntity<List> endpoints = restTemplate.getForEntity("/dev/studio/internal/endpoints", List.class);
        assertThat(endpoints.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(endpoints.getBody()).isNotEmpty();

        HttpHeaders headers = new HttpHeaders();
        headers.set(StudioTraceFilter.HEADER_TRACE, "unit-trace-1");
        ResponseEntity<List> res = restTemplate.exchange(
                "/sample/n1", HttpMethod.GET, new HttpEntity<>(headers), List.class
        );
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getHeaders().getFirst(StudioTraceFilter.HEADER_TRACE_ID)).isEqualTo("unit-trace-1");
        assertThat(res.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("true");
        assertThat(Integer.parseInt(res.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT))).isEqualTo(4);

        ResponseEntity<ApiTraceRecord> trace = restTemplate.getForEntity(
                "/dev/studio/internal/traces/unit-trace-1", ApiTraceRecord.class
        );
        assertThat(trace.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(trace.getBody()).isNotNull();
        assertThat(trace.getBody().nPlusOneDetected()).isTrue();
        assertThat(trace.getBody().sqlQueries()).hasSize(4);

        ResponseEntity<Map> info = restTemplate.getForEntity("/dev/studio/internal/info", Map.class);
        assertThat(info.getBody()).containsEntry("path", "/dev/studio").containsEntry("dataSourceDetected", true);
    }
}
