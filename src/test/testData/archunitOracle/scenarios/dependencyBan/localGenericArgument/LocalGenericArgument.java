package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

import java.util.List;

public class LocalGenericArgument {
    void use() {
        List<Infra> infras = Holder.list();
        Holder.consume(infras);
    }
}
