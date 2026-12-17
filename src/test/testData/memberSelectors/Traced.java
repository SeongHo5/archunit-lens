package com.example.sel;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Marker
@Retention(RetentionPolicy.RUNTIME)
public @interface Traced {
}
