package com.example.shared;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraSupport;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public class Holder {
    public static Infra get() {
        return new Infra();
    }

    public static Object object() {
        return new Infra();
    }

    public static Object[] objects() {
        return new Object[0];
    }

    public static InfraSupport.Kind kind() {
        return InfraSupport.Kind.FIRST;
    }

    public static InfraSupport.Resource resource() {
        return new InfraSupport.Resource();
    }

    public static InfraSupport.Items items() {
        return new InfraSupport.Items();
    }

    public static class KindBox<T extends InfraSupport.Kind> {
        public T get() {
            return null;
        }
    }

    public record Wrapper(Object value) {
    }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Described {
        Class<?> type() default Object.class;

        InfraSupport.Kind kind() default InfraSupport.Kind.FIRST;
    }
}
