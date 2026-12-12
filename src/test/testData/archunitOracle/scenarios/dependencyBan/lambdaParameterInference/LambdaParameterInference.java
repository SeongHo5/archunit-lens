package com.example.domain;

import com.example.shared.Holder;

public class LambdaParameterInference {
    void use() {
        Holder.list().forEach(infra -> infra.doIt());
    }
}
