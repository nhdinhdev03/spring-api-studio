package io.github.nhdinhdev03.apistudio.demo;

import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;

/**
 * Test fixture ensuring user subpackages under {@code io.github.nhdinhdev03.apistudio.demo}
 * are NOT mistakenly excluded as internal Spring API Studio frames.
 */
public final class DemoOriginTestCaller {

    private DemoOriginTestCaller() {
    }

    public static SqlOriginResolver.OriginInfo invoke(SqlOriginResolver resolver) {
        return resolver.resolve();
    }
}
