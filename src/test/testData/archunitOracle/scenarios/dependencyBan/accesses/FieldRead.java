package com.example.domain;

import com.example.shared.Holder;

public class FieldRead {
    String name() {
        return Holder.get().name;
    }
}
