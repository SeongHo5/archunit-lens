package com.example.subject;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Audited
@Retention(RetentionPolicy.RUNTIME)
public @interface Traced {
}
