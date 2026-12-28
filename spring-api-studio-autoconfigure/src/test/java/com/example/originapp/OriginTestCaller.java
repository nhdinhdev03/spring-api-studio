package com.example.originapp;

import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;

public final class OriginTestCaller {

    private OriginTestCaller() {
    }

    public static SqlOriginResolver.OriginInfo invoke(SqlOriginResolver resolver) {
        return resolver.resolve();
    }
}
