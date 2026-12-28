package io.github.nhdinhdev03.apistudio.test;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContext;
import io.github.nhdinhdev03.apistudio.profiler.StudioTraceContextHolder;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.UUID;

/**
 * JUnit 5 extension backing {@link AssertNoNPlusOne}, {@link MaxSqlQueries},
 * {@link AssertNoDuplicateQueries}, {@link AssertNoOsiv}, and {@link SqlBudget}.
 *
 * <p>Uses {@link BeforeTestExecutionCallback} and {@link AfterTestExecutionCallback} so that
 * {@code @BeforeEach} fixture setup SQL is excluded from the test method's SQL budget.
 *
 * <p>Annotation precedence per constraint (highest to lowest):
 * method-level specific annotation &gt; method-level {@link SqlBudget}
 * &gt; class-level specific annotation &gt; class-level {@link SqlBudget}.
 * Distinct annotations (for example {@link AssertNoNPlusOne} and {@link MaxSqlQueries}) merge cleanly.
 */
public class SqlProfilerExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback {

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(SqlProfilerExtension.class);
    private static final String STATE_KEY = "traceState";

    private record TraceState(StudioTraceContext previous, StudioTraceContext current) {
    }

    @Override
    public void beforeTestExecution(ExtensionContext context) {
        String traceId = "junit-" + buildShortTraceId(context);
        StudioTraceContext current = new StudioTraceContext(traceId);
        StudioTraceContext previous = StudioTraceContextHolder.swap(current);
        context.getStore(NAMESPACE).put(STATE_KEY, new TraceState(previous, current));
    }

    @Override
    public void afterTestExecution(ExtensionContext context) {
        TraceState state = context.getStore(NAMESPACE).remove(STATE_KEY, TraceState.class);
        if (state == null) {
            return;
        }
        try {
            // Never mask the original test failure with a secondary SQL assertion error.
            if (context.getExecutionException().isPresent()) {
                return;
            }
            SqlAssertionFormatter.SqlConstraints constraints = resolveConstraints(context);
            if (!constraints.hasAnyConstraint()) {
                return;
            }
            String testName = formatTestName(context);
            ApiTraceRecord trace = SqlProfilerSession.buildTraceRecord(
                    state.current().getTraceId(),
                    "JUNIT",
                    testName,
                    state.current(),
                    constraints.nPlusOneThreshold(),
                    constraints.duplicateThreshold(),
                    SqlAssertionFormatter.DEFAULT_SLOW_QUERY_MS
            );
            SqlAssertionFormatter.EvaluationResult eval = SqlAssertionFormatter.evaluate(trace, constraints);
            if (eval.hasViolations()) {
                throw new AssertionError(SqlAssertionFormatter.formatReport(testName, trace, eval));
            }
        } finally {
            StudioTraceContextHolder.swap(state.previous());
        }
    }

    private static SqlAssertionFormatter.SqlConstraints resolveConstraints(ExtensionContext context) {
        Method method = context.getTestMethod().orElse(null);
        Class<?> testClass = context.getTestClass().orElse(null);

        SqlBudget methodBudget = findOnMethod(method, SqlBudget.class);
        SqlBudget classBudget = findOnClassHierarchy(testClass, SqlBudget.class);

        MaxSqlQueries methodMax = findOnMethod(method, MaxSqlQueries.class);
        MaxSqlQueries classMax = findOnClassHierarchy(testClass, MaxSqlQueries.class);

        AssertNoNPlusOne methodNPlusOne = findOnMethod(method, AssertNoNPlusOne.class);
        AssertNoNPlusOne classNPlusOne = findOnClassHierarchy(testClass, AssertNoNPlusOne.class);

        AssertNoDuplicateQueries methodDup = findOnMethod(method, AssertNoDuplicateQueries.class);
        AssertNoDuplicateQueries classDup = findOnClassHierarchy(testClass, AssertNoDuplicateQueries.class);

        AssertNoOsiv methodOsiv = findOnMethod(method, AssertNoOsiv.class);
        AssertNoOsiv classOsiv = findOnClassHierarchy(testClass, AssertNoOsiv.class);

        int maxQueries = -1;
        int maxSelects = -1;
        if (classBudget != null) {
            if (classBudget.maxQueries() >= 0) {
                maxQueries = classBudget.maxQueries();
            }
            if (classBudget.maxSelects() >= 0) {
                maxSelects = classBudget.maxSelects();
            }
        }
        if (classMax != null) {
            if (classMax.selectOnly()) {
                maxSelects = classMax.value();
            } else {
                maxQueries = classMax.value();
            }
        }
        if (methodBudget != null) {
            if (methodBudget.maxQueries() >= 0) {
                maxQueries = methodBudget.maxQueries();
            }
            if (methodBudget.maxSelects() >= 0) {
                maxSelects = methodBudget.maxSelects();
            }
        }
        if (methodMax != null) {
            if (methodMax.selectOnly()) {
                maxSelects = methodMax.value();
            } else {
                maxQueries = methodMax.value();
            }
        }

        long maxSqlTimeMs = -1L;
        if (classBudget != null && classBudget.maxSqlTimeMs() >= 0) {
            maxSqlTimeMs = classBudget.maxSqlTimeMs();
        }
        if (methodBudget != null && methodBudget.maxSqlTimeMs() >= 0) {
            maxSqlTimeMs = methodBudget.maxSqlTimeMs();
        }

        boolean checkNPlusOne = false;
        int nPlusOneThreshold = SqlAssertionFormatter.DEFAULT_N_PLUS_ONE_THRESHOLD;
        if (methodNPlusOne != null) {
            checkNPlusOne = true;
            nPlusOneThreshold = Math.max(2, methodNPlusOne.threshold());
        } else if (methodBudget != null) {
            checkNPlusOne = !methodBudget.allowNPlusOne();
            nPlusOneThreshold = Math.max(2, methodBudget.nPlusOneThreshold());
        } else if (classNPlusOne != null) {
            checkNPlusOne = true;
            nPlusOneThreshold = Math.max(2, classNPlusOne.threshold());
        } else if (classBudget != null) {
            checkNPlusOne = !classBudget.allowNPlusOne();
            nPlusOneThreshold = Math.max(2, classBudget.nPlusOneThreshold());
        }

        boolean checkDuplicates = false;
        int duplicateThreshold = SqlAssertionFormatter.DEFAULT_DUPLICATE_THRESHOLD;
        if (methodDup != null) {
            checkDuplicates = true;
            duplicateThreshold = Math.max(2, methodDup.threshold());
        } else if (methodBudget != null) {
            checkDuplicates = !methodBudget.allowDuplicates();
            duplicateThreshold = Math.max(2, methodBudget.duplicateThreshold());
        } else if (classDup != null) {
            checkDuplicates = true;
            duplicateThreshold = Math.max(2, classDup.threshold());
        } else if (classBudget != null) {
            checkDuplicates = !classBudget.allowDuplicates();
            duplicateThreshold = Math.max(2, classBudget.duplicateThreshold());
        }

        boolean checkOsiv = false;
        if (methodOsiv != null) {
            checkOsiv = true;
        } else if (methodBudget != null) {
            checkOsiv = !methodBudget.allowOsiv();
        } else if (classOsiv != null) {
            checkOsiv = true;
        } else if (classBudget != null) {
            checkOsiv = !classBudget.allowOsiv();
        }

        return new SqlAssertionFormatter.SqlConstraints(
                maxQueries,
                maxSelects,
                maxSqlTimeMs,
                checkNPlusOne,
                nPlusOneThreshold,
                checkDuplicates,
                duplicateThreshold,
                checkOsiv
        );
    }

    private static <A extends Annotation> A findOnMethod(Method method, Class<A> annotationType) {
        if (method == null) {
            return null;
        }
        return AnnotatedElementUtils.findMergedAnnotation(method, annotationType);
    }

    private static <A extends Annotation> A findOnClassHierarchy(Class<?> testClass, Class<A> annotationType) {
        Class<?> current = testClass;
        while (current != null && current != Object.class) {
            A found = AnnotatedElementUtils.findMergedAnnotation(current, annotationType);
            if (found != null) {
                return found;
            }
            if (!Modifier.isStatic(current.getModifiers())) {
                current = current.getEnclosingClass();
            } else {
                break;
            }
        }
        return null;
    }

    private static String buildShortTraceId(ExtensionContext context) {
        String raw = context.getTestClass().map(Class::getSimpleName).orElse("test")
                + "-" + context.getTestMethod().map(Method::getName).orElse("method")
                + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String sanitized = raw.replaceAll("[^A-Za-z0-9_-]", "_");
        return sanitized.length() <= 58 ? sanitized : sanitized.substring(0, 58);
    }

    private static String formatTestName(ExtensionContext context) {
        String className = context.getTestClass().map(Class::getName).orElse("<unknown>");
        String methodName = context.getTestMethod().map(Method::getName).orElse(context.getDisplayName());
        return className + "#" + methodName + "()";
    }
}
