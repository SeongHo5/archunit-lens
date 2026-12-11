package com.example.annotations;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Marker
@Retention(RetentionPolicy.SOURCE)
public @interface SourceComposed {
}
