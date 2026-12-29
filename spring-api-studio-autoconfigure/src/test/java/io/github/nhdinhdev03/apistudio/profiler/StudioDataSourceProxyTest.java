package io.github.nhdinhdev03.apistudio.profiler;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.nhdinhdev03.apistudio.model.SqlQueryEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.InfrastructureProxy;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.SmartDataSource;

import javax.sql.DataSource;
import java.io.Closeable;
import java.io.PrintWriter;
import java.io.StringReader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StudioDataSourceProxyTest {

    @AfterEach
    void cleanup() {
        StudioTraceContextHolder.clear();
    }

    private HikariDataSource newH2Pool() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:proxy_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1");
        cfg.setUsername("sa");
        cfg.setMaximumPoolSize(2);
        return new HikariDataSource(cfg);
    }

    @Test
    void preservesAutoCloseableCloseableInfrastructureProxyEqualsAndHashCode() throws Exception {
        HikariDataSource raw = newH2Pool();
        StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
        DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(raw, "dataSource");
        DataSource proxiedAgainSameBean = (DataSource) bpp.postProcessAfterInitialization(proxied, "dataSource");

        assertThat(proxied).isInstanceOf(StudioProxyMarker.class)
                .isInstanceOf(InfrastructureProxy.class)
                .isInstanceOf(AutoCloseable.class)
                .isInstanceOf(Closeable.class);
        assertThat(proxiedAgainSameBean).isSameAs(proxied);
        assertThat(((InfrastructureProxy) proxied).getWrappedObject()).isSameAs(raw);
        assertThat(proxied.isWrapperFor(HikariDataSource.class)).isTrue();
        assertThat(proxied.unwrap(HikariDataSource.class)).isSameAs(raw);
        assertThat(proxied.isWrapperFor(StudioProxyMarker.class)).isTrue();
        assertThat(proxied.equals(proxied)).isTrue();
        assertThat(proxied.equals(raw)).isTrue();
        assertThat(proxied.hashCode()).isEqualTo(raw.hashCode());

        ((Closeable) proxied).close();
        assertThat(raw.isClosed()).isTrue();
    }

    @Test
    void preservesSmartDataSourceAndPreventsDoubleWrappingDelegatingDataSource() throws Exception {
        HikariDataSource raw = newH2Pool();
        try {
            SmartDataSource smart = new SmartDataSource() {
                @Override
                public boolean shouldClose(Connection con) {
                    return true;
                }

                @Override
                public Connection getConnection() throws SQLException {
                    return raw.getConnection();
                }

                @Override
                public Connection getConnection(String username, String password) throws SQLException {
                    return raw.getConnection(username, password);
                }

                @Override
                public PrintWriter getLogWriter() throws SQLException {
                    return raw.getLogWriter();
                }

                @Override
                public void setLogWriter(PrintWriter out) throws SQLException {
                    raw.setLogWriter(out);
                }

                @Override
                public void setLoginTimeout(int seconds) throws SQLException {
                    raw.setLoginTimeout(seconds);
                }

                @Override
                public int getLoginTimeout() throws SQLException {
                    return raw.getLoginTimeout();
                }

                @Override
                public Logger getParentLogger() {
                    return Logger.getGlobal();
                }

                @Override
                public <T> T unwrap(Class<T> iface) throws SQLException {
                    return raw.unwrap(iface);
                }

                @Override
                public boolean isWrapperFor(Class<?> iface) throws SQLException {
                    return raw.isWrapperFor(iface);
                }
            };
            StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
            DataSource wrappedSmart = (DataSource) bpp.postProcessAfterInitialization(smart, "smartDs");
            assertThat(wrappedSmart).isInstanceOf(SmartDataSource.class);

            DelegatingDataSource delegating = new DelegatingDataSource(wrappedSmart);
            DataSource postProcessedDelegating = (DataSource) bpp.postProcessAfterInitialization(delegating, "delegatingDs");
            assertThat(postProcessedDelegating).isSameAs(delegating);

            try (Connection conn = postProcessedDelegating.getConnection();
                 Statement stmt = conn.createStatement()) {
                assertThat(conn).isInstanceOf(StudioProxyMarker.class);
                assertThat(stmt).isInstanceOf(StudioProxyMarker.class);
                assertThat(stmt.getConnection()).isSameAs(conn);
            }
        } finally {
            raw.close();
        }
    }

    @Test
    void capturesSparseSettersClobBytesBatchClearBatchRowsTxAndRawSqlException() throws Exception {
        HikariDataSource raw = newH2Pool();
        StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
        DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(raw, "dataSource");

        try (Connection setup = raw.getConnection(); Statement s = setup.createStatement()) {
            s.execute("CREATE TABLE items (id INT PRIMARY KEY, label VARCHAR(64), payload BLOB, notes CLOB)");
            s.execute("INSERT INTO items (id, label) VALUES (1, 'one'), (2, 'two')");
        }

        StudioTraceContext ctx = new StudioTraceContext("proxy-trace");
        StudioTraceContextHolder.set(ctx);

        try (Connection conn = proxied.getConnection()) {
            conn.setAutoCommit(false);

            // ResultSet row counting via executeQuery
            try (PreparedStatement ps = conn.prepareStatement("SELECT id, label FROM items WHERE id >= ? ORDER BY id")) {
                ps.setInt(1, 1);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs).isInstanceOf(StudioProxyMarker.class);
                    while (rs.next()) {
                        assertThat(rs.getInt(1)).isPositive();
                    }
                }
            }

            // ResultSet row counting via execute() + getResultSet()
            try (Statement st = conn.createStatement()) {
                assertThat(st.execute("SELECT id FROM items")).isTrue();
                try (ResultSet rs = st.getResultSet()) {
                    while (rs.next()) {
                        assertThat(rs.getInt(1)).isPositive();
                    }
                }
            }

            // Sparse setters: setObject(byte[]), setClob(Reader), clearParameters
            try (PreparedStatement ins = conn.prepareStatement(
                    "INSERT INTO items (id, label, payload, notes) VALUES (?, ?, ?, ?)")) {
                ins.setInt(1, 999);
                ins.setString(2, "temp");
                ins.clearParameters();

                ins.setInt(1, 10);
                ins.setString(2, "blob-row");
                ins.setObject(3, "abc".getBytes(StandardCharsets.UTF_8));
                ins.setClob(4, new StringReader("hello-clob"));
                assertThat(ins.executeUpdate()).isEqualTo(1);
            }

            // clearBatch discards pending batch, empty executeBatch records NO phantom 0-batch
            try (PreparedStatement batch = conn.prepareStatement("INSERT INTO items (id, label) VALUES (?, ?)")) {
                batch.setInt(1, 20);
                batch.setString(2, "discarded");
                batch.addBatch();
                batch.clearBatch();
                assertThat(batch.executeBatch()).isEmpty();

                batch.setInt(1, 21);
                batch.setString(2, "first-batch");
                batch.addBatch();
                batch.setInt(1, 22);
                batch.setString(2, "second-batch");
                batch.addBatch();
                assertThat(batch.executeBatch()).hasSize(2);
            }

            conn.commit();

            // Rollback + raw SQLException propagation inside executeQuery
            try (Statement bad = conn.createStatement()) {
                assertThatThrownBy(() -> bad.executeQuery("SELECT * FROM does_not_exist_table"))
                        .isInstanceOf(SQLException.class);
            }
            conn.rollback();
        } finally {
            raw.close();
        }

        assertThat(ctx.getConnectionAcquisitions()).isEqualTo(1);
        assertThat(ctx.getTransactionCommits()).isEqualTo(1);
        assertThat(ctx.getTransactionRollbacks()).isEqualTo(1);

        List<SqlQueryEvent> events = ctx.snapshotEvents();
        assertThat(events).hasSize(5);

        assertThat(events.get(0).rowCount()).isEqualTo(2L);
        assertThat(events.get(0).parameters()).containsExactly("1");

        assertThat(events.get(1).rowCount()).isEqualTo(2L);

        assertThat(events.get(2).parameters()).containsExactly("10", "'blob-row'", "<binary>", "<clob>");
        assertThat(events.get(2).rowCount()).isEqualTo(1L);

        assertThat(events.get(3).batchSize()).isEqualTo(2);
        assertThat(events.get(3).rowCount()).isEqualTo(2L);
        assertThat(events.get(3).parameters()).containsExactly("21", "'first-batch'");

        assertThat(events.get(4).failed()).isTrue();
        assertThat(events.get(4).errorMessage()).contains("DOES_NOT_EXIST_TABLE");
    }

    @Test
    void recordsRegisterOutParameterOnCallableStatement() throws Exception {
        InvocationHandler noopHandler = (proxy, method, args) -> switch (method.getName()) {
            case "execute" -> Boolean.FALSE;
            case "isWrapperFor" -> Boolean.FALSE;
            case "getConnection" -> null;
            case "close", "registerOutParameter" -> null;
            default -> null;
        };
        CallableStatement fakeCallable = (CallableStatement) Proxy.newProxyInstance(
                CallableStatement.class.getClassLoader(),
                new Class<?>[]{CallableStatement.class},
                noopHandler
        );
        Connection fakeConn = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "prepareCall" -> fakeCallable;
                    case "isWrapperFor" -> Boolean.FALSE;
                    default -> null;
                }
        );
        DataSource fakeDs = (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConnection" -> fakeConn;
                    case "isWrapperFor" -> Boolean.FALSE;
                    default -> null;
                }
        );

        StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
        DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(fakeDs, "fakeDs");

        StudioTraceContext ctx = new StudioTraceContext("callable-trace");
        StudioTraceContextHolder.set(ctx);

        try (Connection c = proxied.getConnection();
             CallableStatement cs = c.prepareCall("{call compute_total(?, ?)}")) {
            cs.setInt(1, 5);
            cs.registerOutParameter(2, Types.NUMERIC);
            cs.execute();
        }

        SqlQueryEvent event = ctx.snapshotEvents().get(0);
        assertThat(event.parameters()).containsExactly("5", "<out>");
    }

    @Test
    void skipsParameterCaptureWhenUntraced() throws Exception {
        HikariDataSource raw = newH2Pool();
        StudioDataSourceProxyPostProcessor bpp = new StudioDataSourceProxyPostProcessor();
        DataSource proxied = (DataSource) bpp.postProcessAfterInitialization(raw, "dataSource");

        try (Connection conn = proxied.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT ?")) {
            ps.setString(1, "untraced-secret");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
            }
            // Now attach a trace context mid-lifecycle: previous untraced setString MUST NOT have been captured.
            StudioTraceContext ctx = new StudioTraceContext("late-trace");
            StudioTraceContextHolder.set(ctx);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
            }
            assertThat(ctx.snapshotEvents()).hasSize(1);
            assertThat(ctx.snapshotEvents().get(0).parameters()).isEmpty();
        } finally {
            raw.close();
        }
    }
}
