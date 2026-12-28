package io.github.nhdinhdev03.apistudio.introspect;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.nhdinhdev03.apistudio.model.EndpointInfo;
import io.github.nhdinhdev03.apistudio.model.ParamInfo;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.condition.PathPatternsRequestCondition;
import org.springframework.web.servlet.mvc.condition.PatternsRequestCondition;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Introspects Spring MVC {@link RequestMappingHandlerMapping} directly so Spring API Studio
 * works seamlessly even when springdoc-openapi is not on the classpath.
 */
public class StudioEndpointIntrospector {

    private static final ParameterNameDiscoverer PARAM_NAME_DISCOVERER = new DefaultParameterNameDiscoverer();

    private static final String PAGEABLE_CLASS = "org.springframework.data.domain.Pageable";
    private static final String SORT_CLASS = "org.springframework.data.domain.Sort";
    private static final String MULTIPART_FILE_CLASS = "org.springframework.web.multipart.MultipartFile";
    private static final String SERVLET_PART_CLASS = "jakarta.servlet.http.Part";
    private static final String SCHEMA_ANNOTATION = "io.swagger.v3.oas.annotations.media.Schema";
    private static final String TAG_ANNOTATION = "io.swagger.v3.oas.annotations.tags.Tag";
    private static final String HIDDEN_ANNOTATION = "io.swagger.v3.oas.annotations.Hidden";
    private static final List<String> AUTH_ANNOTATIONS = List.of(
            "org.springframework.security.access.prepost.PreAuthorize",
            "org.springframework.security.access.annotation.Secured",
            "jakarta.annotation.security.RolesAllowed",
            "javax.annotation.security.RolesAllowed"
    );

    private final RequestMappingHandlerMapping handlerMapping;
    private final ObjectMapper objectMapper;
    private volatile List<EndpointInfo> cachedEndpoints;

    public StudioEndpointIntrospector(RequestMappingHandlerMapping handlerMapping, ObjectMapper objectMapper) {
        this.handlerMapping = handlerMapping;
        this.objectMapper = objectMapper;
    }

    /**
     * Returns a cached snapshot of discovered Spring MVC endpoints.
     */
    public List<EndpointInfo> discoverEndpoints() {
        return discoverEndpoints(false);
    }

    /**
     * Returns discovered Spring MVC endpoints, optionally bypassing and refreshing the cached snapshot.
     */
    public List<EndpointInfo> discoverEndpoints(boolean forceRefresh) {
        if (handlerMapping == null) {
            return List.of();
        }
        if (!forceRefresh) {
            List<EndpointInfo> existing = cachedEndpoints;
            if (existing != null) {
                return existing;
            }
        }
        List<EndpointInfo> discovered = scanEndpoints();
        cachedEndpoints = discovered;
        return discovered;
    }

    private List<EndpointInfo> scanEndpoints() {
        List<EndpointInfo> discovered = new ArrayList<>();
        Map<RequestMappingInfo, HandlerMethod> methods = handlerMapping.getHandlerMethods();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : methods.entrySet()) {
            RequestMappingInfo mappingInfo = entry.getKey();
            HandlerMethod handler = entry.getValue();
            Class<?> beanType = handler.getBeanType();
            String className = beanType.getName();
            if (isExcludedController(className) || isHidden(handler)) {
                continue;
            }

            Set<String> paths = extractPaths(mappingInfo);
            Set<RequestMethod> httpMethods = mappingInfo.getMethodsCondition().getMethods();
            if (httpMethods.isEmpty()) {
                httpMethods = Set.of(RequestMethod.GET);
            }

            String tag = deriveTag(beanType);
            boolean requiresAuth = detectRequiresAuth(handler);
            List<ParamInfo> pathParams = extractPathParams(handler);
            List<ParamInfo> queryParams = extractQueryParams(handler);
            List<ParamInfo> headerParams = extractHeaderParams(handler);
            boolean multipart = detectMultipart(handler);
            String sampleBody = multipart ? null : extractSampleBody(handler);
            String consumes = resolveConsumes(mappingInfo, multipart, sampleBody);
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
                            sampleBody,
                            headerParams,
                            multipart,
                            consumes
                    ));
                }
            }
        }

        discovered.sort(Comparator.comparing(EndpointInfo::tag)
                .thenComparing(EndpointInfo::path)
                .thenComparing(EndpointInfo::method));
        return List.copyOf(discovered);
    }

    private boolean isHidden(HandlerMethod handler) {
        return hasAnnotationInHierarchy(handler.getMethod(), HIDDEN_ANNOTATION)
                || hasAnnotationInHierarchy(handler.getBeanType(), HIDDEN_ANNOTATION);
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
        AnnotationAttributes attrs = AnnotatedElementUtils.findMergedAnnotationAttributes(
                beanType, TAG_ANNOTATION, false, false
        );
        if (attrs != null && attrs.containsKey("name")) {
            String name = attrs.getString("name");
            if (name != null && !name.isBlank()) {
                return name.trim();
            }
        }
        String simple = beanType.getSimpleName();
        if (simple.endsWith("Controller")) {
            simple = simple.substring(0, simple.length() - "Controller".length());
        }
        return simple.isBlank() ? "Default" : simple;
    }

    private boolean detectRequiresAuth(HandlerMethod handler) {
        for (String annotationName : AUTH_ANNOTATIONS) {
            if (hasAnnotationInHierarchy(handler.getMethod(), annotationName)
                    || hasAnnotationInHierarchy(handler.getBeanType(), annotationName)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAnnotationInHierarchy(AnnotatedElement element, String annotationName) {
        return AnnotatedElementUtils.findMergedAnnotationAttributes(element, annotationName, false, false) != null;
    }

    private List<ParamInfo> extractPathParams(HandlerMethod handler) {
        List<ParamInfo> params = new ArrayList<>();
        for (MethodParameter mp : handler.getMethodParameters()) {
            mp.initParameterNameDiscovery(PARAM_NAME_DISCOVERER);
            PathVariable pv = mp.getParameterAnnotation(PathVariable.class);
            if (pv != null) {
                String name = resolveParamName(pv.name(), pv.value(), mp.getParameterName());
                if (name == null || name.isBlank()) {
                    name = "id";
                }
                UnwrappedType unwrapped = unwrapOptional(mp.getGenericParameterType());
                boolean required = pv.required() && !unwrapped.optional();
                String sample = resolveParamSample(name, unwrapped.rawClass(), mp.getParameter(), null);
                params.add(new ParamInfo(name, unwrapped.rawClass().getSimpleName(), required, null, sample));
            }
        }
        return params;
    }

    private List<ParamInfo> extractQueryParams(HandlerMethod handler) {
        List<ParamInfo> params = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (MethodParameter mp : handler.getMethodParameters()) {
            mp.initParameterNameDiscovery(PARAM_NAME_DISCOVERER);
            Class<?> paramType = mp.getParameterType();
            String typeName = paramType.getName();

            if (PAGEABLE_CLASS.equals(typeName)) {
                addUniqueParam(params, seen, new ParamInfo("page", "int", false, "0", "0"));
                addUniqueParam(params, seen, new ParamInfo("size", "int", false, "20", "20"));
                addUniqueParam(params, seen, new ParamInfo("sort", "String", false, null, "id,asc"));
                continue;
            }
            if (SORT_CLASS.equals(typeName)) {
                addUniqueParam(params, seen, new ParamInfo("sort", "String", false, null, "id,asc"));
                continue;
            }

            RequestParam rp = mp.getParameterAnnotation(RequestParam.class);
            if (rp != null) {
                if (Map.class.isAssignableFrom(paramType) || isMultipartType(mp.getGenericParameterType())) {
                    continue;
                }
                String name = resolveParamName(rp.name(), rp.value(), mp.getParameterName());
                if (name == null || name.isBlank()) {
                    continue;
                }
                String defaultVal = ValueConstants.DEFAULT_NONE.equals(rp.defaultValue()) ? null : rp.defaultValue();
                UnwrappedType unwrapped = unwrapOptional(mp.getGenericParameterType());
                boolean required = rp.required() && defaultVal == null && !unwrapped.optional();
                String sample = resolveParamSample(name, unwrapped.rawClass(), mp.getParameter(), defaultVal);
                addUniqueParam(params, seen, new ParamInfo(name, unwrapped.rawClass().getSimpleName(), required, defaultVal, sample));
                continue;
            }

            if (mp.hasParameterAnnotation(ModelAttribute.class)) {
                expandModelAttributeParams(mp.getParameterType(), params, seen);
            }
        }
        return params;
    }

    private void expandModelAttributeParams(Class<?> modelType, List<ParamInfo> target, Set<String> seen) {
        if (isSimpleType(modelType) || modelType.isEnum() || modelType.isArray()
                || Collection.class.isAssignableFrom(modelType) || Map.class.isAssignableFrom(modelType)
                || isFrameworkOrJdkType(modelType)) {
            return;
        }
        if (modelType.isRecord()) {
            for (RecordComponent component : modelType.getRecordComponents()) {
                if (isJsonIgnored(modelType, component)) {
                    continue;
                }
                String name = resolveRecordJsonName(modelType, component);
                UnwrappedType unwrapped = unwrapOptional(component.getGenericType());
                if (!isSimpleType(unwrapped.rawClass()) && !unwrapped.rawClass().isEnum()) {
                    continue;
                }
                String sample = resolveParamSample(name, unwrapped.rawClass(), component, null);
                addUniqueParam(target, seen, new ParamInfo(name, unwrapped.rawClass().getSimpleName(), false, null, sample));
            }
            return;
        }
        for (Field field : collectFields(modelType)) {
            if (isJsonIgnored(field)) {
                continue;
            }
            String name = resolveFieldJsonName(field);
            UnwrappedType unwrapped = unwrapOptional(field.getGenericType());
            if (!isSimpleType(unwrapped.rawClass()) && !unwrapped.rawClass().isEnum()) {
                continue;
            }
            String sample = resolveParamSample(name, unwrapped.rawClass(), field, null);
            addUniqueParam(target, seen, new ParamInfo(name, unwrapped.rawClass().getSimpleName(), false, null, sample));
        }
    }

    private List<ParamInfo> extractHeaderParams(HandlerMethod handler) {
        List<ParamInfo> params = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (MethodParameter mp : handler.getMethodParameters()) {
            mp.initParameterNameDiscovery(PARAM_NAME_DISCOVERER);
            RequestHeader rh = mp.getParameterAnnotation(RequestHeader.class);
            if (rh == null) {
                continue;
            }
            Class<?> paramType = mp.getParameterType();
            if (Map.class.isAssignableFrom(paramType)
                    || "org.springframework.http.HttpHeaders".equals(paramType.getName())) {
                continue;
            }
            String name = resolveParamName(rh.name(), rh.value(), mp.getParameterName());
            if (name == null || name.isBlank()) {
                continue;
            }
            String defaultVal = ValueConstants.DEFAULT_NONE.equals(rh.defaultValue()) ? null : rh.defaultValue();
            UnwrappedType unwrapped = unwrapOptional(mp.getGenericParameterType());
            boolean required = rh.required() && defaultVal == null && !unwrapped.optional();
            String sample = resolveParamSample(name, unwrapped.rawClass(), mp.getParameter(), defaultVal);
            addUniqueParam(params, seen, new ParamInfo(name, unwrapped.rawClass().getSimpleName(), required, defaultVal, sample));
        }
        return params;
    }

    private boolean detectMultipart(HandlerMethod handler) {
        for (MethodParameter mp : handler.getMethodParameters()) {
            if (mp.hasParameterAnnotation(RequestPart.class) || isMultipartType(mp.getGenericParameterType())) {
                return true;
            }
        }
        return false;
    }

    private boolean isMultipartType(Type type) {
        if (type instanceof Class<?> clazz) {
            String name = clazz.getName();
            if (MULTIPART_FILE_CLASS.equals(name) || SERVLET_PART_CLASS.equals(name)) {
                return true;
            }
            return clazz.isArray() && isMultipartType(clazz.getComponentType());
        }
        if (type instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> raw) {
            if (Collection.class.isAssignableFrom(raw) || raw == Optional.class) {
                Type[] args = pt.getActualTypeArguments();
                return args.length > 0 && isMultipartType(args[0]);
            }
        }
        return false;
    }

    private String resolveConsumes(RequestMappingInfo info, boolean multipart, String sampleBody) {
        Set<MediaType> mediaTypes = info.getConsumesCondition().getConsumableMediaTypes();
        if (!mediaTypes.isEmpty()) {
            return mediaTypes.iterator().next().toString();
        }
        if (multipart) {
            return MediaType.MULTIPART_FORM_DATA_VALUE;
        }
        if (sampleBody != null) {
            return MediaType.APPLICATION_JSON_VALUE;
        }
        return null;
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
        if (depth > 3) {
            return new LinkedHashMap<>();
        }
        if (type instanceof ParameterizedType pt) {
            Type raw = pt.getRawType();
            if (raw instanceof Class<?> rawClass) {
                Type[] args = pt.getActualTypeArguments();
                if (rawClass == Optional.class && args.length > 0) {
                    return buildSampleObject(args[0], depth, visited);
                }
                if (Collection.class.isAssignableFrom(rawClass)) {
                    Type elemType = args.length > 0 ? args[0] : String.class;
                    return List.of(buildSampleObject(elemType, depth + 1, new LinkedHashSet<>(visited)));
                }
                if (Map.class.isAssignableFrom(rawClass)) {
                    return Map.of("key", "value");
                }
            }
        }
        if (!(type instanceof Class<?> clazz)) {
            return "string";
        }
        if (clazz == byte[].class) {
            return "";
        }
        if (clazz.isArray()) {
            return List.of(buildSampleObject(clazz.getComponentType(), depth + 1, new LinkedHashSet<>(visited)));
        }
        if (isSimpleType(clazz)) {
            return sampleScalar("value", clazz);
        }
        if (clazz.isEnum()) {
            return sampleEnum(clazz);
        }
        if (isFrameworkOrJdkType(clazz) || !visited.add(clazz)) {
            return new LinkedHashMap<>();
        }

        Map<String, Object> sample = new LinkedHashMap<>();
        if (clazz.isRecord()) {
            for (RecordComponent component : clazz.getRecordComponents()) {
                if (isJsonIgnored(clazz, component)) {
                    continue;
                }
                String jsonName = resolveRecordJsonName(clazz, component);
                String schemaExample = extractSchemaExample(component);
                sample.put(
                        jsonName,
                        buildFieldSample(jsonName, component.getGenericType(), schemaExample, depth, visited)
                );
            }
        } else {
            for (Field field : collectFields(clazz)) {
                if (isJsonIgnored(field)) {
                    continue;
                }
                String jsonName = resolveFieldJsonName(field);
                if (sample.containsKey(jsonName)) {
                    continue;
                }
                String schemaExample = extractSchemaExample(field);
                sample.put(
                        jsonName,
                        buildFieldSample(jsonName, field.getGenericType(), schemaExample, depth, visited)
                );
            }
        }
        visited.remove(clazz);
        return sample;
    }

    private Object buildFieldSample(
            String fieldName,
            Type fieldType,
            String schemaExample,
            int depth,
            Set<Class<?>> visited
    ) {
        UnwrappedType unwrapped = unwrapOptional(fieldType);
        if (schemaExample != null && (isSimpleType(unwrapped.rawClass()) || unwrapped.rawClass().isEnum())) {
            return parseExampleValue(schemaExample, unwrapped.rawClass());
        }
        if (fieldType instanceof Class<?> c && isSimpleType(c)) {
            return sampleScalar(fieldName, c);
        }
        if (fieldType instanceof ParameterizedType pt
                && pt.getRawType() instanceof Class<?> raw && raw == Optional.class) {
            return buildFieldSample(fieldName, pt.getActualTypeArguments()[0], schemaExample, depth, visited);
        }
        return buildSampleObject(fieldType, depth + 1, visited);
    }

    private List<Field> collectFields(Class<?> clazz) {
        List<Class<?>> hierarchy = new ArrayList<>();
        Class<?> current = clazz;
        while (current != null && current != Object.class && !isFrameworkOrJdkType(current)) {
            hierarchy.add(current);
            current = current.getSuperclass();
        }
        Collections.reverse(hierarchy);

        Map<String, Field> byName = new LinkedHashMap<>();
        for (Class<?> level : hierarchy) {
            for (Field field : level.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || field.isSynthetic()) {
                    continue;
                }
                byName.put(field.getName(), field);
            }
        }
        return new ArrayList<>(byName.values());
    }

    private boolean isJsonIgnored(Field field) {
        JsonIgnore ignore = field.getAnnotation(JsonIgnore.class);
        return ignore != null && ignore.value();
    }

    private boolean isJsonIgnored(Class<?> recordClass, RecordComponent component) {
        JsonIgnore ignore = component.getAnnotation(JsonIgnore.class);
        if (ignore != null && ignore.value()) {
            return true;
        }
        if (component.getAccessor() != null) {
            JsonIgnore accessorIgnore = component.getAccessor().getAnnotation(JsonIgnore.class);
            if (accessorIgnore != null && accessorIgnore.value()) {
                return true;
            }
        }
        try {
            Field backing = recordClass.getDeclaredField(component.getName());
            return isJsonIgnored(backing);
        } catch (NoSuchFieldException ignored) {
            return false;
        }
    }

    private String resolveFieldJsonName(Field field) {
        JsonProperty prop = field.getAnnotation(JsonProperty.class);
        if (prop != null && !prop.value().isBlank()) {
            return prop.value();
        }
        return field.getName();
    }

    private String resolveRecordJsonName(Class<?> recordClass, RecordComponent component) {
        JsonProperty prop = component.getAnnotation(JsonProperty.class);
        if (prop != null && !prop.value().isBlank()) {
            return prop.value();
        }
        if (component.getAccessor() != null) {
            JsonProperty accessorProp = component.getAccessor().getAnnotation(JsonProperty.class);
            if (accessorProp != null && !accessorProp.value().isBlank()) {
                return accessorProp.value();
            }
        }
        try {
            Field backing = recordClass.getDeclaredField(component.getName());
            return resolveFieldJsonName(backing);
        } catch (NoSuchFieldException ignored) {
            return component.getName();
        }
    }

    private String extractSchemaExample(AnnotatedElement element) {
        if (element == null) {
            return null;
        }
        AnnotationAttributes attrs = AnnotatedElementUtils.findMergedAnnotationAttributes(
                element, SCHEMA_ANNOTATION, false, false
        );
        if (attrs != null && attrs.containsKey("example")) {
            String example = attrs.getString("example");
            if (example != null && !example.isBlank()) {
                return example;
            }
        }
        return null;
    }

    private String resolveParamSample(String name, Class<?> type, AnnotatedElement element, String defaultValue) {
        if (defaultValue != null) {
            return defaultValue;
        }
        String schemaExample = extractSchemaExample(element);
        if (schemaExample != null) {
            return schemaExample;
        }
        if (type.isEnum()) {
            return sampleEnum(type);
        }
        return String.valueOf(sampleScalar(name, type));
    }

    private Object parseExampleValue(String example, Class<?> type) {
        try {
            if (type == boolean.class || type == Boolean.class) {
                return Boolean.parseBoolean(example);
            }
            if (type == byte.class || type == Byte.class) {
                return Byte.parseByte(example);
            }
            if (type == short.class || type == Short.class) {
                return Short.parseShort(example);
            }
            if (type == int.class || type == Integer.class) {
                return Integer.parseInt(example);
            }
            if (type == long.class || type == Long.class) {
                return Long.parseLong(example);
            }
            if (type == BigInteger.class) {
                return new BigInteger(example);
            }
            if (type == double.class || type == Double.class || type == float.class || type == Float.class) {
                return Double.parseDouble(example);
            }
            if (type == BigDecimal.class) {
                return new BigDecimal(example);
            }
        } catch (NumberFormatException ignored) {
            return example;
        }
        return example;
    }

    private UnwrappedType unwrapOptional(Type type) {
        if (type instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> raw) {
            if (raw == Optional.class) {
                Type[] args = pt.getActualTypeArguments();
                if (args.length > 0 && args[0] instanceof Class<?> inner) {
                    return new UnwrappedType(inner, true);
                }
                if (args.length > 0 && args[0] instanceof ParameterizedType innerPt
                        && innerPt.getRawType() instanceof Class<?> innerRaw) {
                    return new UnwrappedType(innerRaw, true);
                }
                return new UnwrappedType(String.class, true);
            }
            return new UnwrappedType(raw, false);
        }
        if (type instanceof Class<?> clazz) {
            return new UnwrappedType(clazz, false);
        }
        return new UnwrappedType(Object.class, false);
    }

    private boolean isSimpleType(Class<?> clazz) {
        return clazz.isPrimitive()
                || clazz == String.class
                || Number.class.isAssignableFrom(clazz)
                || clazz == Boolean.class
                || clazz == UUID.class
                || clazz == LocalDate.class
                || clazz == LocalDateTime.class
                || clazz == LocalTime.class
                || clazz == Instant.class
                || clazz == OffsetDateTime.class
                || clazz == ZonedDateTime.class;
    }

    private boolean isFrameworkOrJdkType(Class<?> clazz) {
        String name = clazz.getName();
        return name.startsWith("java.") || name.startsWith("jakarta.") || name.startsWith("org.springframework.");
    }

    private String sampleEnum(Class<?> enumClass) {
        Object[] constants = enumClass.getEnumConstants();
        return (constants != null && constants.length > 0) ? constants[0].toString() : "VALUE";
    }

    private Object sampleScalar(String name, Class<?> type) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (type == String.class) {
            if (lower.contains("email")) {
                return "user@example.com";
            }
            if (lower.contains("password")) {
                return "changeme";
            }
            if (lower.contains("sku")) {
                return "SKU-001";
            }
            if (lower.contains("name") || lower.contains("customer")) {
                return "Example Name";
            }
            if (lower.contains("category")) {
                return "general";
            }
            if (lower.contains("token")) {
                return "<token>";
            }
            return "string";
        }
        if (type == boolean.class || type == Boolean.class) {
            return true;
        }
        if (type == byte.class || type == Byte.class || type == short.class || type == Short.class) {
            return 1;
        }
        if (type == int.class || type == Integer.class) {
            return lower.contains("qty") || lower.contains("quantity") ? 2 : 1;
        }
        if (type == long.class || type == Long.class) {
            return 1L;
        }
        if (type == BigInteger.class) {
            return BigInteger.ONE;
        }
        if (type == double.class || type == Double.class || type == float.class || type == Float.class) {
            return 19.99;
        }
        if (type == BigDecimal.class) {
            return new BigDecimal("19.99");
        }
        if (type == UUID.class) {
            return "00000000-0000-0000-0000-000000000001";
        }
        if (type == LocalDate.class) {
            return "2026-01-15";
        }
        if (type == LocalDateTime.class) {
            return "2026-01-15T12:00:00";
        }
        if (type == LocalTime.class) {
            return "12:00:00";
        }
        if (type == Instant.class || type == OffsetDateTime.class || type == ZonedDateTime.class) {
            return "2026-01-15T12:00:00Z";
        }
        return "value";
    }

    private String resolveParamName(String nameAttr, String valueAttr, String discoveredName) {
        if (nameAttr != null && !nameAttr.isBlank()) {
            return nameAttr;
        }
        if (valueAttr != null && !valueAttr.isBlank()) {
            return valueAttr;
        }
        return discoveredName;
    }

    private void addUniqueParam(List<ParamInfo> params, Set<String> seen, ParamInfo info) {
        if (seen.add(info.name())) {
            params.add(info);
        }
    }

    private String humanizeMethodName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private record UnwrappedType(Class<?> rawClass, boolean optional) {
    }
}
