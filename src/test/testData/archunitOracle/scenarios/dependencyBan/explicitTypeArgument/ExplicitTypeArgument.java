package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

import java.util.Collections;

public class ExplicitTypeArgument {
    void use() {
        Holder.consume(Collections.<Infra>emptyList());
    }
}
