package io.github.nhdinhdev03.apistudio.model;

/**
 * Parameter metadata discovered from a Spring MVC controller handler.
 */
public record ParamInfo(
        String name,
        String type,
        boolean required,
        String defaultValue,
        String sampleValue
) {
}
