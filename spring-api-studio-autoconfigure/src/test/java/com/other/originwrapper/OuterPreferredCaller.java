package com.other.originwrapper;

import com.example.originapp.OriginTestCaller;
import io.github.nhdinhdev03.apistudio.profiler.SqlOriginResolver;

public final class OuterPreferredCaller {

    private OuterPreferredCaller() {
    }

    public static SqlOriginResolver.OriginInfo invokeThroughInner(SqlOriginResolver resolver) {
        return OriginTestCaller.invoke(resolver);
    }
}
