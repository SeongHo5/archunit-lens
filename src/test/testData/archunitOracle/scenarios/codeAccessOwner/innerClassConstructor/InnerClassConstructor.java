package com.example.access;

import java.util.Objects;

public class InnerClassConstructor {
    Object explicitNullCheck(Object value) {
        return Objects.requireNonNull(value);
    }

    class Inner {
    }
}
