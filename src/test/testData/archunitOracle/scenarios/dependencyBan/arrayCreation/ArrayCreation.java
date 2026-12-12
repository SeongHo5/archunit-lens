package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

public class ArrayCreation {
    void use() {
        Holder.consume(new Infra[2]);
    }
}
