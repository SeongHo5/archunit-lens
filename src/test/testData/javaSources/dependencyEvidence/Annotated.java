package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder.Described;

class Annotated {
    @Described(type = Infra.class)
    void explicit() {
    }

    @Described
    void defaults() {
    }
}
