package com.example.shared;

import com.example.infrastructure.Infra;

public final class CyclicDefaults {
    private CyclicDefaults() {
    }

    public @interface Looping {
        Looping value() default @Looping;

        Class<?> type() default Infra.class;
    }

    public @interface First {
        Second value() default @Second;
    }

    public @interface Second {
        First value() default @First;

        Class<?> type() default Infra.class;
    }
}
