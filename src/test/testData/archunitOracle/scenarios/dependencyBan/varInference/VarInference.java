package com.example.domain;

import com.example.shared.Holder;

public class VarInference {
    void use() {
        var infra = Holder.get();
        infra.doIt();
    }
}
