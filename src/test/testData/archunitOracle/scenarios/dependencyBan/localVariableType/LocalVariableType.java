package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

public class LocalVariableType {
    void use() {
        Infra infra = Holder.get();
        Holder.consume(infra);
    }
}
