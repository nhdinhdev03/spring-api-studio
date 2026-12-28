package io.github.nhdinhdev03.apistudio.profiler;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves the application call site for a SQL query and detects OSIV lazy-loading during view/JSON serialization.
 */
public final class SqlOriginResolver {

    /**
     * Captured origin summary for a single SQL execution.
     */
    public record OriginInfo(String origin, List<String> stackFrames, boolean osivTriggered) {
    }

    private static final int MAX_STACK_SCAN = 200;
    private static final int MAX_CAPTURED_FRAMES = 5;

    private static final List<String> IGNORED_PREFIXES = List.of(
            "java.",
            "javax.",
            "jakarta.",
            "sun.",
            "jdk.",
            "com.sun.",
            "org.springframework.",
            "org.hibernate.",
            "com.zaxxer.",
            "org.h2.",
            "org.postgresql.",
            "com.mysql.",
            "org.mariadb.",
            "org.sqlite.",
            "io.github.nhdinhdev03.apistudio.autoconfigure.",
            "io.github.nhdinhdev03.apistudio.introspect.",
            "io.github.nhdinhdev03.apistudio.model.",
            "io.github.nhdinhdev03.apistudio.profiler.",
            "io.github.nhdinhdev03.apistudio.web.",
            "io.github.nhdinhdev03.apistudio.test.",
            "org.apache.catalina.",
            "org.apache.coyote.",
            "org.apache.tomcat.",
            "org.eclipse.jetty.",
            "io.undertow.",
            "org.junit.",
            "org.mockito."
    );

    private static final StackWalker STACK_WALKER = StackWalker.getInstance();

    private final List<String> basePackages;

    public SqlOriginResolver() {
        this(List.of());
    }

    public SqlOriginResolver(List<String> basePackages) {
        if (basePackages == null || basePackages.isEmpty()) {
            this.basePackages = List.of();
        } else {
            List<String> cleaned = new ArrayList<>();
            for (String pkg : basePackages) {
                if (pkg != null) {
                    String trimmed = pkg.trim();
                    while (trimmed.endsWith(".")) {
                        trimmed = trimmed.substring(0, trimmed.length() - 1);
                    }
                    if (!trimmed.isEmpty()) {
                        cleaned.add(trimmed);
                    }
                }
            }
            this.basePackages = List.copyOf(cleaned);
        }
    }

    /**
     * Walks the current thread stack once to determine the query origin and OSIV lazy-load status.
     */
    public OriginInfo resolve() {
        List<StackWalker.StackFrame> preferred = new ArrayList<>(MAX_CAPTURED_FRAMES);
        List<StackWalker.StackFrame> fallback = new ArrayList<>(MAX_CAPTURED_FRAMES);
        boolean[] flags = new boolean[2]; // [0]=sawLazyInit, [1]=osivTriggered

        STACK_WALKER.walk(stream -> {
            stream.limit(MAX_STACK_SCAN).forEach(frame -> {
                String className = frame.getClassName();
                String methodName = frame.getMethodName();

                if (isHibernateLazyInit(className, methodName)) {
                    flags[0] = true;
                } else if (flags[0] && isSerializationOrViewFrame(className)) {
                    flags[1] = true;
                }

                if (isIgnored(className) || isGeneratedProxy(className)) {
                    return;
                }

                if (!basePackages.isEmpty() && matchesBasePackage(className)) {
                    if (preferred.size() < MAX_CAPTURED_FRAMES) {
                        preferred.add(frame);
                    }
                } else if (fallback.size() < MAX_CAPTURED_FRAMES) {
                    fallback.add(frame);
                }
            });
            return null;
        });

        List<StackWalker.StackFrame> chosen = new ArrayList<>(MAX_CAPTURED_FRAMES);
        chosen.addAll(preferred);
        if (chosen.size() < MAX_CAPTURED_FRAMES) {
            for (StackWalker.StackFrame frame : fallback) {
                if (chosen.size() >= MAX_CAPTURED_FRAMES) {
                    break;
                }
                chosen.add(frame);
            }
        }

        if (chosen.isEmpty()) {
            return new OriginInfo(null, List.of(), flags[1]);
        }

        String origin = formatOrigin(chosen.get(0));
        List<String> formattedFrames = new ArrayList<>(chosen.size());
        for (StackWalker.StackFrame frame : chosen) {
            formattedFrames.add(formatFrame(frame));
        }
        return new OriginInfo(origin, List.copyOf(formattedFrames), flags[1]);
    }

    private boolean matchesBasePackage(String className) {
        for (String pkg : basePackages) {
            if (className.equals(pkg) || className.startsWith(pkg + ".")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isIgnored(String className) {
        for (String prefix : IGNORED_PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isGeneratedProxy(String className) {
        return className.contains("$$SpringCGLIB$$")
                || className.contains("$$EnhancerBySpringCGLIB$$")
                || className.contains("$$FastClassBySpringCGLIB$$")
                || className.contains("$Proxy");
    }

    private static boolean isHibernateLazyInit(String className, String methodName) {
        return className.startsWith("org.hibernate.proxy.")
                || (className.contains("AbstractPersistentCollection") && "initialize".equals(methodName))
                || ("org.hibernate.Hibernate".equals(className) && "initialize".equals(methodName));
    }

    private static boolean isSerializationOrViewFrame(String className) {
        return className.startsWith("com.fasterxml.jackson.databind.ser.")
                || className.startsWith("org.thymeleaf.")
                || className.startsWith("org.springframework.web.servlet.view.");
    }

    private static String formatOrigin(StackWalker.StackFrame frame) {
        String fileName = frame.getFileName();
        int line = frame.getLineNumber();
        if (fileName != null && !fileName.isBlank() && line > 0) {
            return fileName + ":" + line;
        }
        String simpleClass = simpleClassName(frame.getClassName());
        if (line > 0) {
            return simpleClass + "." + frame.getMethodName() + ":" + line;
        }
        return simpleClass + "." + frame.getMethodName();
    }

    private static String formatFrame(StackWalker.StackFrame frame) {
        String fileName = frame.getFileName();
        int line = frame.getLineNumber();
        String location;
        if (fileName != null && !fileName.isBlank()) {
            location = line > 0 ? fileName + ":" + line : fileName;
        } else {
            location = line > 0 ? "line:" + line : "Unknown Source";
        }
        return frame.getClassName() + "#" + frame.getMethodName() + "(" + location + ")";
    }

    private static String simpleClassName(String fullClassName) {
        int lastDot = fullClassName.lastIndexOf('.');
        return (lastDot >= 0 && lastDot < fullClassName.length() - 1)
                ? fullClassName.substring(lastDot + 1)
                : fullClassName;
    }
}
