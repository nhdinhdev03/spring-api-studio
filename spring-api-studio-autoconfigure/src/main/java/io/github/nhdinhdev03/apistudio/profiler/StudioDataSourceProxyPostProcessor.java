package io.github.nhdinhdev03.apistudio.profiler;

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
import java.util.Set;

/**
 * Pure-JDK dynamic proxy BeanPostProcessor that wraps DataSource beans to capture
 * per-request SQL statements and execution times with zero external proxy libraries.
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
                new DataSourceInvocationHandler(target)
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

        private DataSourceInvocationHandler(DataSource target) {
            this.target = target;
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
                    new ConnectionInvocationHandler(connection)
            );
        }
    }

    private static final class ConnectionInvocationHandler implements InvocationHandler {

        private final Connection target;

        private ConnectionInvocationHandler(Connection target) {
            this.target = target;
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
                    new StatementInvocationHandler(statement, boundSql)
            );
            return proxy;
        }
    }

    private static final class StatementInvocationHandler implements InvocationHandler {

        private final Statement target;
        private final String boundSql;
        private String lastBatchSql;

        private StatementInvocationHandler(Statement target, String boundSql) {
            this.target = target;
            this.boundSql = boundSql;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            Object common = handleCommonObjectAndWrapper(proxy, target, method, args);
            if (common != UNHANDLED) {
                return common;
            }
            String name = method.getName();

            if ("addBatch".equals(name) && args != null && args.length > 0 && args[0] instanceof String s) {
                lastBatchSql = s;
                return invokeTarget(target, method, args);
            }

            if (EXECUTE_METHODS.contains(name)) {
                String sql = resolveSql(args);
                StudioTraceContext ctx = StudioTraceContextHolder.get();
                if (ctx == null || sql == null || sql.isBlank()) {
                    return invokeTarget(target, method, args);
                }
                long start = System.nanoTime();
                try {
                    return invokeTarget(target, method, args);
                } finally {
                    long elapsed = System.nanoTime() - start;
                    ctx.recordSql(sql, elapsed);
                }
            }

            return invokeTarget(target, method, args);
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
