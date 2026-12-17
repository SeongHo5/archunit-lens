package com.example.infrastructure;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public final class InfraSupport {
    private InfraSupport() {
    }

    public static final String NAME = "infra";

    public static class Failure extends Exception {
    }

    public @interface Marker {
    }

    @Retention(RetentionPolicy.SOURCE)
    public @interface SourceMarker {
    }

    public enum Kind {
        FIRST,
        SECOND
    }

    public static class Resource implements AutoCloseable {
        @Override
        public void close() {
        }
    }

    public static class Items implements Iterable<String> {
        @Override
        public java.util.Iterator<String> iterator() {
            return java.util.Collections.emptyIterator();
        }
    }

    public record Point(int x, int y) {
    }
}
