package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Pure-JDK dynamic proxy BeanPostProcessor that wraps DataSource beans to capture
 * per-request SQL statements, bound PreparedStatement parameters, batch sizes, and execution times
 * with zero external proxy libraries.
 */
public class StudioDataSourceProxyPostProcessor implements BeanPostProcessor {

    private static final Set<String> EXECUTE_METHODS = Set.of(
            "execute",
            "executeQuery",
            "executeUpdate",
            "executeLargeUpdate",
            "executeBatch",
            "executeLargeBatch"
    );

    private static final Set<String> BATCH_METHODS = Set.of("executeBatch", "executeLargeBatch");

    private static final Set<String> NUMERIC_SETTERS = Set.of(
            "setByte", "setShort", "setInt", "setLong", "setFloat", "setDouble", "setBigDecimal", "setBoolean"
    );

    private static final Set<String> QUOTED_SETTERS = Set.of(
            "setString", "setNString", "setDate", "setTime", "setTimestamp", "setURL"
    );

    private final boolean captureParameters;
    private final boolean maskSensitiveParameters;

    public StudioDataSourceProxyPostProcessor() {
        this(true, true);
    }

    public StudioDataSourceProxyPostProcessor(ApiStudioProperties properties) {
        this(
                properties == null || properties.getSqlProfiler().isCaptureParameters(),
                properties == null || properties.getSqlProfiler().isMaskSensitiveParameters()
        );
    }

    public StudioDataSourceProxyPostProcessor(boolean captureParameters, boolean maskSensitiveParameters) {
        this.captureParameters = captureParameters;
        this.maskSensitiveParameters = maskSensitiveParameters;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource dataSource && !(bean instanceof StudioProxyMarker)) {
            return wrapDataSource(dataSource);
        }
        return bean;
    }

    private DataSource wrapDataSource(DataSource target) {
        ClassLoader cl = target.getClass().getClassLoader();
        if (cl == null) {
            cl = StudioDataSourceProxyPostProcessor.class.getClassLoader();
        }
        return (DataSource) Proxy.newProxyInstance(
                cl,
                new Class<?>[]{DataSource.class, StudioProxyMarker.class},
                new DataSourceInvocationHandler(target, captureParameters, maskSensitiveParameters)
        );
    }

    private static Object handleCommonObjectAndWrapper(Object proxy, Object target, Method method, Object[] args)
            throws Throwable {
        String name = method.getName();
        if ("equals".equals(name) && args != null && args.length == 1) {
            return proxy == args[0] || target.equals(args[0]);
        }
        if ("hashCode".equals(name) && (args == null || args.length == 0)) {
            return System.identityHashCode(proxy);
        }
        if ("toString".equals(name) && (args == null || args.length == 0)) {
            return "SpringApiStudioProxy[" + target + "]";
        }
        if ("isWrapperFor".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> iface) {
            if (iface.isInstance(proxy) || iface.isInstance(target)) {
                return true;
            }
            return invokeTarget(target, method, args);
        }
        if ("unwrap".equals(name) && args != null && args.length == 1 && args[0] instanceof Class<?> iface) {
            if (iface.isInstance(proxy)) {
                return proxy;
            }
            if (iface.isInstance(target)) {
                return target;
            }
            return invokeTarget(target, method, args);
        }
        return UNHANDLED;
    }

    private static final Object UNHANDLED = new Object();

    private static Object invokeTarget(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getTargetException();
            throw cause != null ? cause : e;
        }
    }

    private static final class DataSourceInvocationHandler implements InvocationHandler {

        private final DataSource target;
        private final boolean captureParameters;
        private final boolean maskSensitiveParameters;

        private DataSourceInvocationHandler(
                DataSource target,
                boolean captureParameters,
                boolean maskSensitiveParameters
        ) {
            this.target = target;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            Object result = invokeTarget(target, method, args);
            if ("getConnection".equals(method.getName()) && result instanceof Connection connection) {
                return wrapConnection(connection);
            }
            return result;
        }

        private Connection wrapConnection(Connection connection) {
            ClassLoader cl = connection.getClass().getClassLoader();
            if (cl == null) {
                cl = DataSourceInvocationHandler.class.getClassLoader();
            }
            return (Connection) Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{Connection.class},
                    new ConnectionInvocationHandler(connection, captureParameters, maskSensitiveParameters)
            );
        }
    }

    private static final class ConnectionInvocationHandler implements InvocationHandler {

        private final Connection target;
        private final boolean captureParameters;
        private final boolean maskSensitiveParameters;

        private ConnectionInvocationHandler(
                Connection target,
                boolean captureParameters,
                boolean maskSensitiveParameters
        ) {
            this.target = target;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            String name = method.getName();
            Object result = invokeTarget(target, method, args);

            if (result instanceof CallableStatement callable && "prepareCall".equals(name)) {
                String sql = extractSqlArg(args);
                return wrapStatement(callable, CallableStatement.class, sql);
            }
            if (result instanceof PreparedStatement prepared && "prepareStatement".equals(name)) {
                String sql = extractSqlArg(args);
                return wrapStatement(prepared, PreparedStatement.class, sql);
            }
            if (result instanceof Statement statement && "createStatement".equals(name)) {
                return wrapStatement(statement, Statement.class, null);
            }
            return result;
        }

        private String extractSqlArg(Object[] args) {
            return (args != null && args.length > 0 && args[0] instanceof String s) ? s : null;
        }

        private <T extends Statement> T wrapStatement(T statement, Class<T> iface, String boundSql) {
            ClassLoader cl = statement.getClass().getClassLoader();
            if (cl == null) {
                cl = ConnectionInvocationHandler.class.getClassLoader();
            }
            @SuppressWarnings("unchecked")
            T proxy = (T) Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{iface},
                    new StatementInvocationHandler(statement, boundSql, captureParameters, maskSensitiveParameters)
            );
            return proxy;
        }
    }

    private static final class StatementInvocationHandler implements InvocationHandler {

        private final Statement target;
        private final String boundSql;
        private final boolean captureParameters;
        private final boolean maskSensitiveParameters;
        private final Map<Integer, String> boundParams = new TreeMap<>();
        private String lastBatchSql;
        private int pendingBatchCount = 0;

        private StatementInvocationHandler(
                Statement target,
                String boundSql,
                boolean captureParameters,
                boolean maskSensitiveParameters
        ) {
            this.target = target;
            this.boundSql = boundSql;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            String name = method.getName();

            if ("clearParameters".equals(name)) {
                boundParams.clear();
                return invokeTarget(target, method, args);
            }

            if (captureParameters && args != null && args.length >= 2 && args[0] instanceof Integer index) {
                captureParameterIfSetter(name, index, args[1]);
            }

            if ("addBatch".equals(name)) {
                pendingBatchCount++;
                if (args != null && args.length > 0 && args[0] instanceof String s) {
                    lastBatchSql = s;
                }
                return invokeTarget(target, method, args);
            }

            if ("clearBatch".equals(name)) {
                pendingBatchCount = 0;
                return invokeTarget(target, method, args);
            }

            if (EXECUTE_METHODS.contains(name)) {
                String sql = resolveSql(args);
                int batchCount = BATCH_METHODS.contains(name) ? pendingBatchCount : 0;
                StudioTraceContext ctx = StudioTraceContextHolder.get();
                List<String> paramsSnapshot = (ctx != null && captureParameters && !boundParams.isEmpty())
                        ? new ArrayList<>(boundParams.values())
                        : List.of();
                if (ctx == null || sql == null || sql.isBlank()) {
                    if (BATCH_METHODS.contains(name)) {
                        pendingBatchCount = 0;
                    }
                    return invokeTarget(target, method, args);
                }
                long start = System.nanoTime();
                try {
                    return invokeTarget(target, method, args);
                } finally {
                    long elapsed = System.nanoTime() - start;
                    ctx.recordSql(sql, elapsed, paramsSnapshot, batchCount, maskSensitiveParameters);
                    if (BATCH_METHODS.contains(name)) {
                        pendingBatchCount = 0;
                    }
                }
            }

            return invokeTarget(target, method, args);
        }

        private void captureParameterIfSetter(String methodName, int index, Object value) {
            if ("setNull".equals(methodName)) {
                boundParams.put(index, "NULL");
                return;
            }
            if (value == null) {
                if (methodName.startsWith("set")) {
                    boundParams.put(index, "NULL");
                }
                return;
            }
            if (NUMERIC_SETTERS.contains(methodName)) {
                boundParams.put(index, String.valueOf(value));
            } else if (QUOTED_SETTERS.contains(methodName)) {
                String escaped = String.valueOf(value).replace("'", "''");
                boundParams.put(index, "'" + escaped + "'");
            } else if ("setObject".equals(methodName)) {
                if (value instanceof Number || value instanceof Boolean) {
                    boundParams.put(index, String.valueOf(value));
                } else {
                    String escaped = String.valueOf(value).replace("'", "''");
                    boundParams.put(index, "'" + escaped + "'");
                }
            } else if ("setBytes".equals(methodName) || "setBlob".equals(methodName) || "setBinaryStream".equals(methodName)) {
                boundParams.put(index, "<binary>");
            }
        }

        private String resolveSql(Object[] args) {
            if (args != null && args.length > 0 && args[0] instanceof String s) {
                return s;
            }
            if (boundSql != null) {
                return boundSql;
            }
            return lastBatchSql;
        }
    }
}
