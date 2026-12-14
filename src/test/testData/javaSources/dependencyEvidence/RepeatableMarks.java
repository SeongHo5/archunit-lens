package com.example.shared;

import com.example.infrastructure.Infra;

import java.lang.annotation.Repeatable;

public final class RepeatableMarks {
    private RepeatableMarks() {
    }

    @Repeatable(Marks.class)
    public @interface Mark {
    }

    public @interface Marks {
        Mark[] value();

        Class<?> origin() default Infra.class;
    }
}
