package org.apache.catalina.core;

import java.util.function.Supplier;

/**
 * Test fixture verifying Tomcat Catalina filter-chain frames are excluded from SQL origin traces.
 */
public final class StudioCatalinaTestFilterChain {

    private StudioCatalinaTestFilterChain() {
    }

    public static <T> T invoke(Supplier<T> supplier) {
        return supplier.get();
    }
}
