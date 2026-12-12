package com.example.domain;

import com.example.infrastructure.InfraNested;
import com.example.shared.Described;

public class NestedAnnotationMemberValue {
    @Described(nested = @InfraNested)
    int count;
}
