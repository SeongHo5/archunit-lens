package com.example.domain;

import com.example.shared.Base;
import com.example.shared.Holder;

public class AnonymousSuperConstructorParameter {
    Object create() {
        return new Base(Holder.get()) {
        };
    }
}
