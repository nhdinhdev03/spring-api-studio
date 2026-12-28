package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.InfrastructureProxy;
import org.springframework.core.Ordered;
import org.springframework.util.ClassUtils;

import javax.sql.DataSource;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.sql.Array;
import java.sql.Blob;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Ref;
import java.sql.ResultSet;
import java.sql.SQLXML;
import java.sql.Statement;
import java.sql.Wrapper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pure-JDK dynamic proxy {@link BeanPostProcessor} that wraps {@link DataSource} beans to capture
 * per-request SQL statements, 1-based bound {@link PreparedStatement} parameters, batch sizes,
 * affected/fetched row counts, connection wait timings, transaction commits/rollbacks, failures,
 * and call-site origin frames with zero external proxy libraries.
 */
public class StudioDataSourceProxyPostProcessor implements BeanPostProcessor, Ordered {

    private static final int MAX_CAPTURED_PARAM_LEN = 160;

    private static final SqlOriginResolver.OriginInfo EMPTY_ORIGIN =
            new SqlOriginResolver.OriginInfo(null, List.of(), false);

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
            "setString", "setNString", "setDate", "setTime", "setTimestamp", "setURL", "setRowId"
    );

    private static final Set<String> BINARY_SETTERS = Set.of(
            "setBytes", "setBlob", "setBinaryStream", "setAsciiStream", "setUnicodeStream"
    );

    private static final Set<String> CLOB_SETTERS = Set.of(
            "setClob", "setNClob", "setCharacterStream", "setNCharacterStream"
    );

    private static final Object UNHANDLED = new Object();

    private final boolean captureParameters;
    private final boolean maskSensitiveParameters;
    private final boolean captureStackTrace;
    private final boolean trackRowCount;
    private final SqlOriginResolver originResolver;

    public StudioDataSourceProxyPostProcessor() {
        this(true, true, true, true, new SqlOriginResolver());
    }

    public StudioDataSourceProxyPostProcessor(ApiStudioProperties properties) {
        this(
                properties == null || properties.getSqlProfiler().isCaptureParameters(),
                properties == null || properties.getSqlProfiler().isMaskSensitiveParameters(),
                properties == null || properties.getSqlProfiler().isCaptureStackTrace(),
                properties == null || properties.getSqlProfiler().isTrackRowCount(),
                new SqlOriginResolver(properties == null ? List.of() : properties.getSqlProfiler().getBasePackages())
        );
    }

    public StudioDataSourceProxyPostProcessor(boolean captureParameters, boolean maskSensitiveParameters) {
        this(captureParameters, maskSensitiveParameters, true, true, new SqlOriginResolver());
    }

    public StudioDataSourceProxyPostProcessor(
            boolean captureParameters,
            boolean maskSensitiveParameters,
            boolean captureStackTrace,
            boolean trackRowCount,
            SqlOriginResolver originResolver
    ) {
        this.captureParameters = captureParameters;
        this.maskSensitiveParameters = maskSensitiveParameters;
        this.captureStackTrace = captureStackTrace;
        this.trackRowCount = trackRowCount;
        this.originResolver = originResolver == null ? new SqlOriginResolver() : originResolver;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource dataSource && !isAlreadyProxied(dataSource)) {
            return wrapDataSource(dataSource);
        }
        return bean;
    }

    private DataSource wrapDataSource(DataSource target) {
        ClassLoader cl = resolveProxyClassLoader(
                target.getClass(),
                DataSource.class,
                StudioProxyMarker.class,
                InfrastructureProxy.class
        );
        Set<Class<?>> interfaces = new LinkedHashSet<>();
        for (Class<?> iface : ClassUtils.getAllInterfacesForClassAsSet(target.getClass())) {
            if (iface.isInterface() && Modifier.isPublic(iface.getModifiers()) && isVisibleFrom(cl, iface)) {
                interfaces.add(iface);
            }
        }
        interfaces.add(DataSource.class);
        interfaces.add(StudioProxyMarker.class);
        interfaces.add(InfrastructureProxy.class);

        return (DataSource) Proxy.newProxyInstance(
                cl,
                interfaces.toArray(Class<?>[]::new),
                new DataSourceInvocationHandler(
                        target,
                        captureParameters,
                        maskSensitiveParameters,
                        captureStackTrace,
                        trackRowCount,
                        originResolver
                )
        );
    }

    private static boolean isAlreadyProxied(Object candidate) {
        if (candidate instanceof StudioProxyMarker) {
            return true;
        }
        if (candidate instanceof Wrapper wrapper) {
            try {
                return wrapper.isWrapperFor(StudioProxyMarker.class);
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private static ClassLoader resolveProxyClassLoader(Class<?> targetClass, Class<?>... requiredTypes) {
        ClassLoader ownCl = StudioDataSourceProxyPostProcessor.class.getClassLoader();
        ClassLoader targetCl = targetClass.getClassLoader();
        if (targetCl != null && (targetCl == ownCl || canLoadAll(targetCl, requiredTypes))) {
            return targetCl;
        }
        if (ownCl != null && canLoadAll(ownCl, requiredTypes)) {
            return ownCl;
        }
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null && canLoadAll(tccl, requiredTypes)) {
            return tccl;
        }
        return ownCl != null ? ownCl : ClassLoader.getSystemClassLoader();
    }

    private static boolean canLoadAll(ClassLoader cl, Class<?>... types) {
        for (Class<?> type : types) {
            if (!isVisibleFrom(cl, type)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isVisibleFrom(ClassLoader cl, Class<?> type) {
        if (type.getClassLoader() == null || type.getClassLoader() == cl) {
            return true;
        }
        try {
            return Class.forName(type.getName(), false, cl) == type;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static Object handleCommonObjectAndWrapper(Object proxy, Object target, Method method, Object[] args)
            throws Throwable {
        String name = method.getName();
        if ("getWrappedObject".equals(name) && (args == null || args.length == 0)
                && proxy instanceof InfrastructureProxy) {
            return target;
        }
        if ("equals".equals(name) && args != null && args.length == 1) {
            Object other = args[0];
            if (proxy == other) {
                return true;
            }
            if (other instanceof InfrastructureProxy ip) {
                Object unwrapped = ip.getWrappedObject();
                if (target.equals(unwrapped)) {
                    return true;
                }
            }
            return target.equals(other);
        }
        if ("hashCode".equals(name) && (args == null || args.length == 0)) {
            return target.hashCode();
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
            if (iface.isInstance(target)) {
                return target;
            }
            if (iface.isInstance(proxy)) {
                return proxy;
            }
            return invokeTarget(target, method, args);
        }
        return UNHANDLED;
    }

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
        private final boolean captureStackTrace;
        private final boolean trackRowCount;
        private final SqlOriginResolver originResolver;

        private DataSourceInvocationHandler(
                DataSource target,
                boolean captureParameters,
                boolean maskSensitiveParameters,
                boolean captureStackTrace,
                boolean trackRowCount,
                SqlOriginResolver originResolver
        ) {
            this.target = target;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
            this.captureStackTrace = captureStackTrace;
            this.trackRowCount = trackRowCount;
            this.originResolver = originResolver;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            if ("getConnection".equals(method.getName())) {
                StudioTraceContext ctx = StudioTraceContextHolder.get();
                if (ctx == null) {
                    Object result = invokeTarget(target, method, args);
                    return (result instanceof Connection c && !isAlreadyProxied(c)) ? wrapConnection(c) : result;
                }
                long start = System.nanoTime();
                try {
                    Object result = invokeTarget(target, method, args);
                    return (result instanceof Connection c && !isAlreadyProxied(c)) ? wrapConnection(c) : result;
                } finally {
                    ctx.recordConnectionWait(System.nanoTime() - start);
                }
            }
            return invokeTarget(target, method, args);
        }

        private Connection wrapConnection(Connection connection) {
            ClassLoader cl = resolveProxyClassLoader(
                    connection.getClass(),
                    Connection.class,
                    StudioProxyMarker.class,
                    InfrastructureProxy.class
            );
            return (Connection) Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{Connection.class, StudioProxyMarker.class, InfrastructureProxy.class},
                    new ConnectionInvocationHandler(
                            connection,
                            captureParameters,
                            maskSensitiveParameters,
                            captureStackTrace,
                            trackRowCount,
                            originResolver
                    )
            );
        }
    }

    private static final class ConnectionInvocationHandler implements InvocationHandler {

        private final Connection target;
        private final boolean captureParameters;
        private final boolean maskSensitiveParameters;
        private final boolean captureStackTrace;
        private final boolean trackRowCount;
        private final SqlOriginResolver originResolver;

        private ConnectionInvocationHandler(
                Connection target,
                boolean captureParameters,
                boolean maskSensitiveParameters,
                boolean captureStackTrace,
                boolean trackRowCount,
                SqlOriginResolver originResolver
        ) {
            this.target = target;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
            this.captureStackTrace = captureStackTrace;
            this.trackRowCount = trackRowCount;
            this.originResolver = originResolver;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            String name = method.getName();
            if ("commit".equals(name)) {
                Object result = invokeTarget(target, method, args);
                StudioTraceContext ctx = StudioTraceContextHolder.get();
                if (ctx != null) {
                    ctx.recordCommit();
                }
                return result;
            }
            if ("rollback".equals(name)) {
                Object result = invokeTarget(target, method, args);
                StudioTraceContext ctx = StudioTraceContextHolder.get();
                if (ctx != null) {
                    ctx.recordRollback();
                }
                return result;
            }

            Object result = invokeTarget(target, method, args);
            Connection connProxy = (proxy instanceof Connection c) ? c : target;

            if (result instanceof CallableStatement callable && "prepareCall".equals(name)
                    && !isAlreadyProxied(callable)) {
                return wrapStatement(callable, CallableStatement.class, extractSqlArg(args), connProxy);
            }
            if (result instanceof PreparedStatement prepared && "prepareStatement".equals(name)
                    && !isAlreadyProxied(prepared)) {
                return wrapStatement(prepared, PreparedStatement.class, extractSqlArg(args), connProxy);
            }
            if (result instanceof Statement statement && "createStatement".equals(name)
                    && !isAlreadyProxied(statement)) {
                return wrapStatement(statement, Statement.class, null, connProxy);
            }
            return result;
        }

        private String extractSqlArg(Object[] args) {
            return (args != null && args.length > 0 && args[0] instanceof String s) ? s : null;
        }

        private <T extends Statement> T wrapStatement(
                T statement,
                Class<T> iface,
                String boundSql,
                Connection connectionProxy
        ) {
            ClassLoader cl = resolveProxyClassLoader(
                    statement.getClass(),
                    iface,
                    StudioProxyMarker.class,
                    InfrastructureProxy.class
            );
            @SuppressWarnings("unchecked")
            T proxy = (T) Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{iface, StudioProxyMarker.class, InfrastructureProxy.class},
                    new StatementInvocationHandler(
                            statement,
                            connectionProxy,
                            boundSql,
                            captureParameters,
                            maskSensitiveParameters,
                            captureStackTrace,
                            trackRowCount,
                            originResolver
                    )
            );
            return proxy;
        }
    }

    private static final class StatementInvocationHandler implements InvocationHandler {

        private final Statement target;
        private final Connection connectionProxy;
        private final String boundSql;
        private final boolean captureParameters;
        private final boolean maskSensitiveParameters;
        private final boolean captureStackTrace;
        private final boolean trackRowCount;
        private final SqlOriginResolver originResolver;

        private final Map<Integer, String> boundParams = new TreeMap<>();
        private Map<Integer, String> firstBatchParams;
        private String lastBatchSql;
        private int pendingBatchCount = 0;
        private AtomicLong lastRowCounter;

        private StatementInvocationHandler(
                Statement target,
                Connection connectionProxy,
                String boundSql,
                boolean captureParameters,
                boolean maskSensitiveParameters,
                boolean captureStackTrace,
                boolean trackRowCount,
                SqlOriginResolver originResolver
        ) {
            this.target = target;
            this.connectionProxy = connectionProxy;
            this.boundSql = boundSql;
            this.captureParameters = captureParameters;
            this.maskSensitiveParameters = maskSensitiveParameters;
            this.captureStackTrace = captureStackTrace;
            this.trackRowCount = trackRowCount;
            this.originResolver = originResolver;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            String name = method.getName();

            if ("getConnection".equals(name)) {
                return connectionProxy;
            }

            if ("close".equals(name)) {
                lastRowCounter = null;
                return invokeTarget(target, method, args);
            }

            if ("clearParameters".equals(name)) {
                boundParams.clear();
                return invokeTarget(target, method, args);
            }

            if (captureParameters && args != null && args.length >= 2 && args[0] instanceof Integer index
                    && StudioTraceContextHolder.get() != null) {
                captureParameterIfSetter(name, index, args[1]);
            }

            if ("addBatch".equals(name)) {
                if (pendingBatchCount == 0 && captureParameters && StudioTraceContextHolder.get() != null
                        && !boundParams.isEmpty()) {
                    firstBatchParams = new TreeMap<>(boundParams);
                }
                pendingBatchCount++;
                if (args != null && args.length > 0 && args[0] instanceof String s && lastBatchSql == null) {
                    lastBatchSql = s;
                }
                return invokeTarget(target, method, args);
            }

            if ("clearBatch".equals(name)) {
                pendingBatchCount = 0;
                lastBatchSql = null;
                firstBatchParams = null;
                return invokeTarget(target, method, args);
            }

            if ("getResultSet".equals(name)) {
                Object rsObj = invokeTarget(target, method, args);
                if (trackRowCount && lastRowCounter != null && rsObj instanceof ResultSet rs
                        && !isAlreadyProxied(rs)) {
                    return wrapResultSet(rs, lastRowCounter);
                }
                return rsObj;
            }

            if (EXECUTE_METHODS.contains(name)) {
                return handleExecute(name, method, args);
            }

            return invokeTarget(target, method, args);
        }

        private Object handleExecute(String name, Method method, Object[] args) throws Throwable {
            boolean isBatch = BATCH_METHODS.contains(name);
            String sql = resolveSql(args);
            int batchCount = isBatch ? pendingBatchCount : 0;
            StudioTraceContext ctx = StudioTraceContextHolder.get();

            if (ctx == null || sql == null || sql.isBlank() || (isBatch && pendingBatchCount == 0)) {
                lastRowCounter = null;
                try {
                    return invokeTarget(target, method, args);
                } finally {
                    if (isBatch) {
                        resetBatchState();
                    }
                }
            }

            Map<Integer, String> paramsSnapshot;
            if (!captureParameters) {
                paramsSnapshot = Map.of();
            } else if (isBatch && firstBatchParams != null) {
                paramsSnapshot = new TreeMap<>(firstBatchParams);
            } else if (!boundParams.isEmpty()) {
                paramsSnapshot = new TreeMap<>(boundParams);
            } else {
                paramsSnapshot = Map.of();
            }

            SqlOriginResolver.OriginInfo origin = captureStackTrace ? originResolver.resolve() : EMPTY_ORIGIN;
            long start = System.nanoTime();
            try {
                Object result = invokeTarget(target, method, args);
                long elapsed = System.nanoTime() - start;
                long initialRows = extractInitialRowCount(name, result);
                AtomicLong rowCounter = ctx.recordSql(
                        sql,
                        elapsed,
                        paramsSnapshot,
                        batchCount,
                        maskSensitiveParameters,
                        initialRows,
                        origin.origin(),
                        origin.stackFrames(),
                        origin.osivTriggered(),
                        false,
                        null
                );
                if ("execute".equals(name)) {
                    lastRowCounter = (Boolean.TRUE.equals(result) && trackRowCount) ? rowCounter : null;
                } else {
                    lastRowCounter = null;
                }
                if (trackRowCount && result instanceof ResultSet rs && !isAlreadyProxied(rs)) {
                    return wrapResultSet(rs, rowCounter);
                }
                return result;
            } catch (Throwable t) {
                long elapsed = System.nanoTime() - start;
                lastRowCounter = null;
                ctx.recordSql(
                        sql,
                        elapsed,
                        paramsSnapshot,
                        batchCount,
                        maskSensitiveParameters,
                        -1L,
                        origin.origin(),
                        origin.stackFrames(),
                        origin.osivTriggered(),
                        true,
                        t.getMessage()
                );
                throw t;
            } finally {
                if (isBatch) {
                    resetBatchState();
                }
            }
        }

        private void resetBatchState() {
            pendingBatchCount = 0;
            lastBatchSql = null;
            firstBatchParams = null;
        }

        private long extractInitialRowCount(String name, Object result) {
            if (result instanceof ResultSet) {
                return trackRowCount ? 0L : -1L;
            }
            if ("execute".equals(name) && Boolean.TRUE.equals(result)) {
                return trackRowCount ? 0L : -1L;
            }
            if (("executeUpdate".equals(name) || "executeLargeUpdate".equals(name)) && result instanceof Number n) {
                return Math.max(0L, n.longValue());
            }
            if (result instanceof int[] counts) {
                if (counts.length == 0) {
                    return 0L;
                }
                long sum = 0L;
                boolean anyKnown = false;
                for (int c : counts) {
                    if (c >= 0) {
                        anyKnown = true;
                        sum += c;
                    }
                }
                return anyKnown ? sum : -1L;
            }
            if (result instanceof long[] counts) {
                if (counts.length == 0) {
                    return 0L;
                }
                long sum = 0L;
                boolean anyKnown = false;
                for (long c : counts) {
                    if (c >= 0) {
                        anyKnown = true;
                        sum += c;
                    }
                }
                return anyKnown ? sum : -1L;
            }
            return -1L;
        }

        private ResultSet wrapResultSet(ResultSet resultSet, AtomicLong rowCounter) {
            ClassLoader cl = resolveProxyClassLoader(
                    resultSet.getClass(),
                    ResultSet.class,
                    StudioProxyMarker.class,
                    InfrastructureProxy.class
            );
            return (ResultSet) Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{ResultSet.class, StudioProxyMarker.class, InfrastructureProxy.class},
                    new ResultSetInvocationHandler(resultSet, rowCounter)
            );
        }

        private void captureParameterIfSetter(String methodName, int index, Object value) {
            if ("registerOutParameter".equals(methodName)) {
                boundParams.put(index, "<out>");
                return;
            }
            if ("setNull".equals(methodName)) {
                boundParams.put(index, "NULL");
                return;
            }
            if ("setArray".equals(methodName)) {
                boundParams.put(index, value == null ? "NULL" : "<array>");
                return;
            }
            if ("setSQLXML".equals(methodName)) {
                boundParams.put(index, value == null ? "NULL" : "<xml>");
                return;
            }
            if ("setRef".equals(methodName)) {
                boundParams.put(index, value == null ? "NULL" : "<ref>");
                return;
            }
            if (BINARY_SETTERS.contains(methodName)) {
                boundParams.put(index, value == null ? "NULL" : "<binary>");
                return;
            }
            if (CLOB_SETTERS.contains(methodName)) {
                boundParams.put(index, value == null ? "NULL" : "<clob>");
                return;
            }
            if (value == null) {
                if (NUMERIC_SETTERS.contains(methodName) || QUOTED_SETTERS.contains(methodName)
                        || "setObject".equals(methodName)) {
                    boundParams.put(index, "NULL");
                }
                return;
            }
            if (NUMERIC_SETTERS.contains(methodName)) {
                boundParams.put(index, String.valueOf(value));
            } else if (QUOTED_SETTERS.contains(methodName)) {
                boundParams.put(index, quoteTruncated(value));
            } else if ("setObject".equals(methodName)) {
                if (value instanceof Number || value instanceof Boolean) {
                    boundParams.put(index, String.valueOf(value));
                } else if (value instanceof byte[] || value instanceof Blob || value instanceof InputStream) {
                    boundParams.put(index, "<binary>");
                } else if (value instanceof Clob || value instanceof Reader) {
                    boundParams.put(index, "<clob>");
                } else if (value instanceof Array) {
                    boundParams.put(index, "<array>");
                } else if (value instanceof SQLXML) {
                    boundParams.put(index, "<xml>");
                } else if (value instanceof Ref) {
                    boundParams.put(index, "<ref>");
                } else {
                    boundParams.put(index, quoteTruncated(value));
                }
            }
        }

        private static String quoteTruncated(Object value) {
            String raw = (value instanceof String s) ? s : String.valueOf(value);
            boolean truncated = raw.length() > MAX_CAPTURED_PARAM_LEN;
            if (truncated) {
                raw = raw.substring(0, MAX_CAPTURED_PARAM_LEN);
            }
            String escaped = raw.replace("'", "''");
            return truncated ? "'" + escaped + "...'" : "'" + escaped + "'";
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

    private static final class ResultSetInvocationHandler implements InvocationHandler {

        private final ResultSet target;
        private final AtomicLong rowCounter;

        private ResultSetInvocationHandler(ResultSet target, AtomicLong rowCounter) {
            this.target = target;
            this.rowCounter = rowCounter;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            Object result = invokeTarget(target, method, args);
            if ("next".equals(method.getName()) && (args == null || args.length == 0)
                    && Boolean.TRUE.equals(result)) {
                rowCounter.incrementAndGet();
            }
            return result;
        }
    }
}
