package org.hibernate.proxy;

import java.util.function.Supplier;

public final class StudioOsivTestProxy {

    private StudioOsivTestProxy() {
    }

    public static <T> T simulateLazyInit(Supplier<T> action) {
        return action.get();
    }
}
