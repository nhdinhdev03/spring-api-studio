package io.github.nhdinhdev03.apistudio.introspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.ParamInfo;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.condition.PathPatternsRequestCondition;
import org.springframework.web.servlet.mvc.condition.PatternsRequestCondition;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Introspects Spring MVC RequestMappingHandlerMapping directly so Spring API Studio
 * works seamlessly even when springdoc-openapi is not on the classpath.
 */
public class StudioEndpointIntrospector {

    private final RequestMappingHandlerMapping handlerMapping;
    private final ObjectMapper objectMapper;

    public StudioEndpointIntrospector(RequestMappingHandlerMapping handlerMapping, ObjectMapper objectMapper) {
        this.handlerMapping = handlerMapping;
        this.objectMapper = objectMapper;
    }

    public List<EndpointInfo> discoverEndpoints() {
        List<EndpointInfo> discovered = new ArrayList<>();
        Map<RequestMappingInfo, HandlerMethod> methods = handlerMapping.getHandlerMethods();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : methods.entrySet()) {
            HandlerMethod handler = entry.getValue();
            Class<?> beanType = handler.getBeanType();
            String className = beanType.getName();
            if (isExcludedController(className) || isHidden(handler)) {
                continue;
            }

            Set<String> paths = extractPaths(entry.getKey());
            Set<RequestMethod> httpMethods = entry.getKey().getMethodsCondition().getMethods();
            if (httpMethods.isEmpty()) {
                httpMethods = Set.of(RequestMethod.GET);
            }

            String tag = deriveTag(beanType);
            boolean requiresAuth = detectRequiresAuth(handler);
            List<ParamInfo> pathParams = extractPathParams(handler);
            List<ParamInfo> queryParams = extractQueryParams(handler);
            String sampleBody = extractSampleBody(handler);
            String summary = humanizeMethodName(handler.getMethod().getName());

            for (String path : paths) {
                for (RequestMethod httpMethod : httpMethods) {
                    String methodName = httpMethod.name();
                    String id = methodName + " " + path;
                    discovered.add(new EndpointInfo(
                            id,
                            tag,
                            methodName,
                            path,
                            summary,
                            beanType.getSimpleName(),
                            handler.getMethod().getName(),
                            requiresAuth,
                            pathParams,
                            queryParams,
                            sampleBody
                    ));
                }
            }
        }

        discovered.sort(Comparator.comparing(EndpointInfo::tag)
                .thenComparing(EndpointInfo::path)
                .thenComparing(EndpointInfo::method));
        return discovered;
    }

    private boolean isHidden(HandlerMethod handler) {
        return hasHiddenAnnotation(handler.getBeanType().getAnnotations())
                || hasHiddenAnnotation(handler.getMethod().getAnnotations());
    }

    private boolean hasHiddenAnnotation(Annotation[] annotations) {
        for (Annotation ann : annotations) {
            if ("io.swagger.v3.oas.annotations.Hidden".equals(ann.annotationType().getName())) {
                return true;
            }
        }
        return false;
    }

    private boolean isExcludedController(String className) {
        return className.startsWith("io.github.nhdinhdev03.apistudio.web.")
                || className.startsWith("org.springframework.boot.autoconfigure.web.servlet.error.")
                || className.startsWith("org.springdoc.");
    }

    private Set<String> extractPaths(RequestMappingInfo info) {
        Set<String> result = new LinkedHashSet<>();
        PathPatternsRequestCondition pathPatterns = info.getPathPatternsCondition();
        if (pathPatterns != null) {
            result.addAll(pathPatterns.getPatternValues());
        } else {
            PatternsRequestCondition legacyPatterns = info.getPatternsCondition();
            if (legacyPatterns != null) {
                result.addAll(legacyPatterns.getPatterns());
            }
        }
        return result;
    }

    private String deriveTag(Class<?> beanType) {
        for (Annotation ann : beanType.getAnnotations()) {
            if ("io.swagger.v3.oas.annotations.tags.Tag".equals(ann.annotationType().getName())) {
                String name = invokeStringAnnotationMember(ann, "name");
                if (name != null && !name.isBlank()) {
                    return name.trim();
                }
            }
        }
        String simple = beanType.getSimpleName();
        if (simple.endsWith("Controller")) {
            simple = simple.substring(0, simple.length() - "Controller".length());
        }
        return simple.isBlank() ? "Default" : simple;
    }

    private boolean detectRequiresAuth(HandlerMethod handler) {
        return hasAuthAnnotation(handler.getMethod().getAnnotations())
                || hasAuthAnnotation(handler.getBeanType().getAnnotations());
    }

    private boolean hasAuthAnnotation(Annotation[] annotations) {
        for (Annotation ann : annotations) {
            String n = ann.annotationType().getSimpleName();
            if ("PreAuthorize".equals(n) || "Secured".equals(n) || "RolesAllowed".equals(n)) {
                return true;
            }
        }
        return false;
    }

    private List<ParamInfo> extractPathParams(HandlerMethod handler) {
        List<ParamInfo> params = new ArrayList<>();
        for (MethodParameter mp : handler.getMethodParameters()) {
            PathVariable pv = mp.getParameterAnnotation(PathVariable.class);
            if (pv != null) {
                String name = !pv.name().isBlank() ? pv.name()
                        : (!pv.value().isBlank() ? pv.value() : mp.getParameterName());
                if (name == null || name.isBlank()) {
                    name = "id";
                }
                Class<?> type = mp.getParameterType();
                params.add(new ParamInfo(name, type.getSimpleName(), pv.required(), null,
                        String.valueOf(sampleScalar(name, type))));
            }
        }
        return params;
    }

    private List<ParamInfo> extractQueryParams(HandlerMethod handler) {
        List<ParamInfo> params = new ArrayList<>();
        for (MethodParameter mp : handler.getMethodParameters()) {
            RequestParam rp = mp.getParameterAnnotation(RequestParam.class);
            if (rp != null) {
                String name = !rp.name().isBlank() ? rp.name()
                        : (!rp.value().isBlank() ? rp.value() : mp.getParameterName());
                if (name == null || name.isBlank()) {
                    continue;
                }
                String defaultVal = ValueConstants.DEFAULT_NONE.equals(rp.defaultValue()) ? null : rp.defaultValue();
                Class<?> type = mp.getParameterType();
                String sample = defaultVal != null ? defaultVal : String.valueOf(sampleScalar(name, type));
                params.add(new ParamInfo(name, type.getSimpleName(), rp.required(), defaultVal, sample));
            }
        }
        return params;
    }

    private String extractSampleBody(HandlerMethod handler) {
        for (MethodParameter mp : handler.getMethodParameters()) {
            if (mp.hasParameterAnnotation(RequestBody.class)) {
                Object skeleton = buildSampleObject(mp.getGenericParameterType(), 0, new LinkedHashSet<>());
                if (skeleton == null) {
                    return "{}";
                }
                try {
                    return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(skeleton);
                } catch (Exception ignored) {
                    return "{}";
                }
            }
        }
        return null;
    }

    private Object buildSampleObject(Type type, int depth, Set<Class<?>> visited) {
        if (depth > 2) {
            return new LinkedHashMap<>();
        }
        if (type instanceof ParameterizedType pt) {
            Type raw = pt.getRawType();
            if (raw instanceof Class<?> rawClass && Collection.class.isAssignableFrom(rawClass)) {
                Type[] args = pt.getActualTypeArguments();
                Type elemType = args.length > 0 ? args[0] : String.class;
                return List.of(buildSampleObject(elemType, depth + 1, new LinkedHashSet<>(visited)));
            }
            if (raw instanceof Class<?> rawClass && Map.class.isAssignableFrom(rawClass)) {
                return Map.of("key", "value");
            }
        }
        if (!(type instanceof Class<?> clazz)) {
            return "string";
        }
        if (isSimpleType(clazz)) {
            return sampleScalar("value", clazz);
        }
        if (clazz.isEnum()) {
            Object[] constants = clazz.getEnumConstants();
            return (constants != null && constants.length > 0) ? constants[0].toString() : "VALUE";
        }
        if (clazz.getName().startsWith("java.") || !visited.add(clazz)) {
            return new LinkedHashMap<>();
        }

        Map<String, Object> sample = new LinkedHashMap<>();
        if (clazz.isRecord()) {
            for (RecordComponent component : clazz.getRecordComponents()) {
                sample.put(component.getName(),
                        buildFieldSample(component.getName(), component.getGenericType(), depth, visited));
            }
        } else {
            for (Field field : clazz.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || field.isSynthetic()) {
                    continue;
                }
                sample.put(field.getName(),
                        buildFieldSample(field.getName(), field.getGenericType(), depth, visited));
            }
        }
        visited.remove(clazz);
        return sample;
    }

    private Object buildFieldSample(String fieldName, Type fieldType, int depth, Set<Class<?>> visited) {
        if (fieldType instanceof Class<?> c && isSimpleType(c)) {
            return sampleScalar(fieldName, c);
        }
        return buildSampleObject(fieldType, depth + 1, visited);
    }

    private boolean isSimpleType(Class<?> clazz) {
        return clazz.isPrimitive()
                || clazz == String.class
                || Number.class.isAssignableFrom(clazz)
                || clazz == Boolean.class
                || clazz == LocalDate.class
                || clazz == LocalDateTime.class
                || clazz == Instant.class;
    }

    private Object sampleScalar(String name, Class<?> type) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (type == String.class) {
            if (lower.contains("email")) {
                return "alex@springstudio.dev";
            }
            if (lower.contains("password")) {
                return "studio123";
            }
            if (lower.contains("sku")) {
                return "KEY-MECH-01";
            }
            if (lower.contains("name") || lower.contains("customer")) {
                return "Alex Rivera";
            }
            if (lower.contains("category")) {
                return "Keyboards";
            }
            if (lower.contains("token")) {
                return "<refresh-token>";
            }
            return "string";
        }
        if (type == boolean.class || type == Boolean.class) {
            return true;
        }
        if (type == int.class || type == Integer.class) {
            return lower.contains("qty") || lower.contains("quantity") ? 2 : 1;
        }
        if (type == long.class || type == Long.class) {
            return 1L;
        }
        if (type == double.class || type == Double.class || type == float.class || type == Float.class) {
            return 49.99;
        }
        if (type == BigDecimal.class) {
            return new BigDecimal("49.99");
        }
        if (type == LocalDate.class) {
            return "2026-12-27";
        }
        if (type == LocalDateTime.class || type == Instant.class) {
            return "2026-12-27T12:00:00Z";
        }
        return "value";
    }

    private String humanizeMethodName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private String invokeStringAnnotationMember(Annotation ann, String methodName) {
        try {
            Object val = ann.annotationType().getMethod(methodName).invoke(ann);
            return val instanceof String s ? s : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
