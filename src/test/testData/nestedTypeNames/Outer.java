package com.example.shared;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public class Outer {
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Meta {
    }

    @Meta
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Nested {
    }

    public interface Port {
    }

    public static class Helper {
        public static void help(Helper helper) {
        }
    }
}
