package dev.akinova.zero.kernel.runtime.fixtures;

import java.lang.invoke.MethodHandles;

final class MethodHandlesFixture {
    Object lookup() throws Exception {
        return MethodHandles.privateLookupIn(Object.class, MethodHandles.lookup());
    }
}
