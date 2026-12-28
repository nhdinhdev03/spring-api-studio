package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(SqlProfilerExtension.class)
class SqlProfilerExtensionTest {

    @BeforeEach
    void setupSqlExcludedFromTestBudget() {
        // Setup queries run before BeforeTestExecutionCallback, so they MUST NOT count against test budgets.
        StudioTraceContext ctx = StudioTraceContextHolder.get();
        if (ctx != null) {
            ctx.recordSql("SELECT * FROM setup_table WHERE id = 1", 100_000L);
            ctx.recordSql("SELECT * FROM setup_table WHERE id = 2", 100_000L);
            ctx.recordSql("SELECT * FROM setup_table WHERE id = 3", 100_000L);
        }
    }

    @Test
    @AssertNoNPlusOne
    @MaxSqlQueries(value = 2, selectOnly = true)
    @AssertNoDuplicateQueries
    @AssertNoOsiv
    void passesWhenWithinAllCombinedAnnotations() {
        StudioTraceContextHolder.recordSql("SELECT id FROM orders WHERE id = 1", 500_000L);
        StudioTraceContextHolder.recordSql("INSERT INTO audit (id) VALUES (1)", 200_000L);
        StudioTraceContextHolder.recordSql("SELECT id FROM orders WHERE id = 2", 500_000L);
    }

    @Test
    @SqlBudget(maxQueries = 2, maxSelects = 1, maxSqlTimeMs = 100, allowDuplicates = false, allowOsiv = false)
    void passesSqlBudgetAnnotation() {
        StudioTraceContextHolder.recordSql("SELECT id FROM products WHERE id = 1", 500_000L);
        StudioTraceContextHolder.recordSql("UPDATE products SET stock = 5 WHERE id = 1", 300_000L);
    }

    @Nested
    @MaxSqlQueries(1)
    class NestedOverrideTests {

        @Test
        @MaxSqlQueries(2)
        void methodAnnotationOverridesClassAnnotation() {
            StudioTraceContextHolder.recordSql("SELECT 1", 100_000L);
            StudioTraceContextHolder.recordSql("SELECT 2", 100_000L);
        }
    }

    @Test
    void afterTestExecutionThrowsRichAssertionErrorOnNPlusOneDuplicateOsivAndMaxSelects() throws Exception {
        SqlProfilerExtension ext = new SqlProfilerExtension();

        // N+1 violation
        ExtensionContext n1Ctx = fakeContext(SampleAnnotatedFixtures.class, "nPlusOneMethod", Optional.empty());
        ext.beforeTestExecution(n1Ctx);
        StudioTraceContext ctx = StudioTraceContextHolder.get();
        ctx.recordSql("SELECT * FROM order_items WHERE order_id = 1", 1_000_000L, Map.of(), 0, true, 1L, "OrderSvc.java:42", List.of(), false, false, null);
        ctx.recordSql("SELECT * FROM order_items WHERE order_id = 2", 1_000_000L, Map.of(), 0, true, 1L, "OrderSvc.java:42", List.of(), false, false, null);
        ctx.recordSql("SELECT * FROM order_items WHERE order_id = 3", 1_000_000L, Map.of(), 0, true, 1L, "OrderSvc.java:42", List.of(), false, false, null);
        assertThatThrownBy(() -> ext.afterTestExecution(n1Ctx))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("order_items")
                .hasMessageContaining("OrderSvc.java:42")
                .hasMessageContaining("SELECT * FROM order_items");

        // Duplicate violation
        ExtensionContext dupCtx = fakeContext(SampleAnnotatedFixtures.class, "noDupMethod", Optional.empty());
        ext.beforeTestExecution(dupCtx);
        StudioTraceContextHolder.recordSql("SELECT name FROM cfg WHERE k = 'a'", 100_000L);
        StudioTraceContextHolder.recordSql("SELECT name FROM cfg WHERE k = 'a'", 100_000L);
        assertThatThrownBy(() -> ext.afterTestExecution(dupCtx))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Duplicate")
                .hasMessageContaining("cfg");

        // OSIV violation
        ExtensionContext osivCtx = fakeContext(SampleAnnotatedFixtures.class, "noOsivMethod", Optional.empty());
        ext.beforeTestExecution(osivCtx);
        StudioTraceContextHolder.get().recordSql(
                "SELECT * FROM profiles WHERE user_id = 1", 1_000_000L, Map.of(), 0, true, 1L,
                "UserView.java:18", List.of(), true, false, null
        );
        assertThatThrownBy(() -> ext.afterTestExecution(osivCtx))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("OSIV")
                .hasMessageContaining("profiles");

        // MaxSqlQueries(selectOnly=true) violation
        ExtensionContext selectCtx = fakeContext(SampleAnnotatedFixtures.class, "maxOneSelect", Optional.empty());
        ext.beforeTestExecution(selectCtx);
        StudioTraceContextHolder.recordSql("SELECT 1", 100_000L);
        StudioTraceContextHolder.recordSql("SELECT 2", 100_000L);
        assertThatThrownBy(() -> ext.afterTestExecution(selectCtx))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("SELECT");

        // SqlBudget violation
        ExtensionContext budgetCtx = fakeContext(SampleAnnotatedFixtures.class, "budgetMethod", Optional.empty());
        ext.beforeTestExecution(budgetCtx);
        StudioTraceContextHolder.recordSql("SELECT 1", 100_000L);
        StudioTraceContextHolder.recordSql("SELECT 2", 100_000L);
        assertThatThrownBy(() -> ext.afterTestExecution(budgetCtx))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("SQL Regression Gate FAILED");
    }

    @Test
    void doesNotMaskOriginalTestExceptionAndRestoresPreviousContext() throws Exception {
        SqlProfilerExtension ext = new SqlProfilerExtension();
        StudioTraceContext outer = new StudioTraceContext("outer-ctx");
        StudioTraceContext previous = StudioTraceContextHolder.swap(outer);
        try {
            RuntimeException original = new RuntimeException("boom");
            ExtensionContext ctx = fakeContext(SampleAnnotatedFixtures.class, "maxOneSelect", Optional.of(original));
            ext.beforeTestExecution(ctx);
            StudioTraceContextHolder.recordSql("SELECT 1", 100_000L);
            StudioTraceContextHolder.recordSql("SELECT 2", 100_000L);

            // Must return silently without throwing AssertionError
            ext.afterTestExecution(ctx);
            assertThat(StudioTraceContextHolder.get()).isSameAs(outer);
        } finally {
            StudioTraceContextHolder.swap(previous);
        }
    }

    private ExtensionContext fakeContext(Class<?> testClass, String methodName, Optional<Throwable> ex) throws Exception {
        Method method = testClass.getDeclaredMethod(methodName);
        ExtensionContext ctx = mock(ExtensionContext.class);
        ExtensionContext.Store store = inMemoryStore();
        when(ctx.getTestClass()).thenReturn(Optional.of(testClass));
        when(ctx.getTestMethod()).thenReturn(Optional.of(method));
        when(ctx.getDisplayName()).thenReturn(methodName);
        when(ctx.getExecutionException()).thenReturn(ex);
        when(ctx.getStore(any(ExtensionContext.Namespace.class))).thenReturn(store);
        return ctx;
    }

    private ExtensionContext.Store inMemoryStore() {
        Map<Object, Object> map = new HashMap<>();
        ExtensionContext.Store store = mock(ExtensionContext.Store.class);
        org.mockito.Mockito.doAnswer(inv -> {
            map.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(store).put(any(), any());
        when(store.remove(any(), any())).thenAnswer(inv -> {
            Object removed = map.remove(inv.getArgument(0));
            Class<?> type = inv.getArgument(1);
            return removed == null ? null : type.cast(removed);
        });
        return store;
    }

    static class SampleAnnotatedFixtures {
        @AssertNoNPlusOne
        void nPlusOneMethod() {
        }

        @AssertNoDuplicateQueries
        void noDupMethod() {
        }

        @AssertNoOsiv
        void noOsivMethod() {
        }

        @MaxSqlQueries(value = 1, selectOnly = true)
        void maxOneSelect() {
        }

        @SqlBudget(maxQueries = 1)
        void budgetMethod() {
        }
    }
}
