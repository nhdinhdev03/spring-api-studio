package io.github.nhdinhdev03.apistudio.test.slice;

import io.github.nhdinhdev03.apistudio.profiler.StudioProxyMarker;
import io.github.nhdinhdev03.apistudio.test.AssertNoNPlusOne;
import io.github.nhdinhdev03.apistudio.test.MaxSqlQueries;
import io.github.nhdinhdev03.apistudio.test.SqlProfilerSession;
import io.github.nhdinhdev03.apistudio.test.SqlTraceAssert;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import javax.sql.DataSource;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class SqlProfilerDataJpaSliceTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TestBookRepository bookRepository;

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void seed() {
        bookRepository.saveAll(List.of(
                new TestBook(1L, "Clean Code"),
                new TestBook(2L, "Effective Java")
        ));
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @AssertNoNPlusOne
    @MaxSqlQueries(value = 1, selectOnly = true)
    void autoWrapsDataSourceAndCapturesQueriesInDataJpaSlice() {
        assertThat(dataSource).isInstanceOf(StudioProxyMarker.class);

        SqlProfilerSession.CaptureResult<List<TestBook>> capture =
                SqlProfilerSession.capture((Supplier<List<TestBook>>) bookRepository::findAll);
        assertThat(capture.value()).hasSize(2);
        SqlTraceAssert.assertThat(capture.trace())
                .hasNoNPlusOne()
                .hasSelectCountAtMost(1)
                .hasQueryCountAtMost(1)
                .hasNoFailedQueries();
    }
}
