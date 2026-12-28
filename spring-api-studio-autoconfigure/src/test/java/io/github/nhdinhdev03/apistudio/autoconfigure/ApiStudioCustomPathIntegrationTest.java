package io.github.nhdinhdev03.apistudio.autoconfigure;

import com.zaxxer.hikari.HikariDataSource;
import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.model.SqlExplainResult;
import io.github.nhdinhdev03.apistudio.model.StudioInfoResponse;
import io.github.nhdinhdev03.apistudio.model.TraceComparison;
import io.github.nhdinhdev03.apistudio.profiler.StudioProxyMarker;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.InfrastructureProxy;
import org.springframework.core.ParameterizedTypeReference;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = ApiStudioCustomPathIntegrationTest.TestApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.api-studio.path=dev/studio/",
                "spring.api-studio.title=Custom Studio",
                "spring.datasource.url=jdbc:h2:mem:autoconfigtest;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.api-studio.sql-profiler.n-plus-one-threshold=3",
                "spring.api-studio.sql-profiler.capture-parameters=true",
                "spring.api-studio.sql-profiler.explain.enabled=true"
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

            @GetMapping("/single")
            public List<String> singleQuery() {
                return jdbcTemplate.queryForList("SELECT name FROM items ORDER BY id", String.class);
            }
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private DataSource dataSource;

    @Test
    void wrapsDataSourceNormalizesPathServesAssetsExplainsAndComparesTraces() {
        assertThat(dataSource).isInstanceOf(StudioProxyMarker.class);

        ResponseEntity<String> ui = restTemplate.getForEntity("/dev/studio", String.class);
        assertThat(ui.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ui.getBody())
                .contains("<script id=\"studio-config\" type=\"application/json\">")
                .doesNotContain("__SPRING_API_STUDIO_CONFIG__")
                .contains("Custom Studio");

        assertThat(restTemplate.getForEntity("/dev/studio/assets/app.css", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/dev/studio/assets/app.js", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/dev/studio/assets/favicon.svg", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/dev/studio/assets/unknown.js", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<String> traversal = restTemplate.getForEntity(
                "/dev/studio/assets/..%2F..%2Fapplication.yml", String.class
        );
        assertThat(traversal.getStatusCode()).isIn(HttpStatus.NOT_FOUND, HttpStatus.BAD_REQUEST);

        HttpHeaders h1 = new HttpHeaders();
        h1.set(StudioTraceFilter.HEADER_TRACE, "unit-trace-1");
        ResponseEntity<List<String>> res1 = restTemplate.exchange(
                "/sample/n1", HttpMethod.GET, new HttpEntity<>(h1), new ParameterizedTypeReference<>() {}
        );
        assertThat(res1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res1.getBody()).containsExactly("A", "B", "C");
        assertThat(res1.getHeaders().getFirst(StudioTraceFilter.HEADER_N_PLUS_ONE)).isEqualTo("true");

        HttpHeaders h2 = new HttpHeaders();
        h2.set(StudioTraceFilter.HEADER_TRACE, "unit-trace-2");
        ResponseEntity<List<String>> res2 = restTemplate.exchange(
                "/sample/single", HttpMethod.GET, new HttpEntity<>(h2), new ParameterizedTypeReference<>() {}
        );
        assertThat(res2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res2.getBody()).containsExactly("A", "B", "C");
        assertThat(res2.getHeaders().getFirst(StudioTraceFilter.HEADER_SQL_COUNT)).isEqualTo("1");

        ResponseEntity<ApiTraceRecord> trace = restTemplate.getForEntity(
                "/dev/studio/internal/traces/unit-trace-1", ApiTraceRecord.class
        );
        assertThat(trace.getBody()).isNotNull();
        assertThat(trace.getBody().nPlusOneDetected()).isTrue();
        assertThat(trace.getBody().sqlQueries()).hasSize(4);
        assertThat(trace.getBody().sqlQueries().get(1).parameters()).containsExactly("1");
        assertThat(trace.getBody().sqlQueries().get(1).renderedSql()).contains("WHERE id = 1");

        ResponseEntity<SqlExplainResult> explain = restTemplate.postForEntity(
                "/dev/studio/internal/traces/unit-trace-1/queries/2/explain", null, SqlExplainResult.class
        );
        assertThat(explain.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(explain.getBody()).isNotNull();
        assertThat(explain.getBody().dialect()).isEqualTo("h2");
        assertThat(explain.getBody().rawPlan()).isNotBlank();

        ResponseEntity<TraceComparison> cmpResolved = restTemplate.getForEntity(
                "/dev/studio/internal/traces/compare?baseline=unit-trace-1&candidate=unit-trace-2",
                TraceComparison.class
        );
        assertThat(cmpResolved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cmpResolved.getBody()).isNotNull();
        assertThat(cmpResolved.getBody().nPlusOneResolved()).isTrue();
        assertThat(cmpResolved.getBody().nPlusOneRegressed()).isFalse();
        assertThat(cmpResolved.getBody().sqlCountReductionPct()).isEqualTo(75.0);

        ResponseEntity<TraceComparison> cmpRegressed = restTemplate.getForEntity(
                "/dev/studio/internal/traces/compare?baseline=unit-trace-2&candidate=unit-trace-1",
                TraceComparison.class
        );
        assertThat(cmpRegressed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cmpRegressed.getBody()).isNotNull();
        assertThat(cmpRegressed.getBody().nPlusOneRegressed()).isTrue();

        assertThat(restTemplate.getForEntity("/dev/studio/internal/traces/missing-id", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<StudioInfoResponse> info = restTemplate.getForEntity(
                "/dev/studio/internal/info", StudioInfoResponse.class
        );
        assertThat(info.getBody()).isNotNull();
        assertThat(info.getBody().path()).isEqualTo("/dev/studio");
        assertThat(info.getBody().basePath()).isEqualTo("/dev/studio");
        assertThat(info.getBody().captureParameters()).isTrue();
        assertThat(info.getBody().explainEnabled()).isTrue();
        assertThat(info.getBody().productionProfileWarning()).isFalse();
    }

    @Test
    void closesProxiedHikariDataSourceCleanlyWhenContextCloses() {
        String dbName = "close_test_" + UUID.randomUUID().toString().replace("-", "");
        SpringApplication app = new SpringApplication(TestApp.class);
        ConfigurableApplicationContext ctx = app.run(
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1",
                "--spring.datasource.username=sa",
                "--spring.api-studio.path=/close-studio"
        );
        DataSource proxied = ctx.getBean(DataSource.class);
        assertThat(proxied).isInstanceOf(StudioProxyMarker.class)
                .isInstanceOf(InfrastructureProxy.class);
        HikariDataSource raw = (HikariDataSource) ((InfrastructureProxy) proxied).getWrappedObject();
        assertThat(raw.isClosed()).isFalse();

        ctx.close();
        assertThat(raw.isClosed()).isTrue();
    }
}
