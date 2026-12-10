package com.example.domain;

import com.example.shared.Holder;

public class ChainedCall {
    void use() {
        Holder.get().doIt();
    }
}
