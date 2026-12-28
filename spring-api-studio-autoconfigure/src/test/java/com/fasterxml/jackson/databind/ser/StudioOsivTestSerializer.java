package com.fasterxml.jackson.databind.ser;

import java.util.function.Supplier;

public final class StudioOsivTestSerializer {

    private StudioOsivTestSerializer() {
    }

    public static <T> T simulateSerialize(Supplier<T> action) {
        return action.get();
    }
}
