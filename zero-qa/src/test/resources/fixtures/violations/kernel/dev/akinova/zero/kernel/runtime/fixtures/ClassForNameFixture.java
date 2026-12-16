package dev.akinova.zero.kernel.runtime.fixtures;

final class ClassForNameFixture {
    Object load() throws Exception {
        return Class.forName("java.lang.String");
    }
}
