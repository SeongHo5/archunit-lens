package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

public class Cast {
    void use() {
        Holder.consume((Infra) Holder.object());
    }
}
