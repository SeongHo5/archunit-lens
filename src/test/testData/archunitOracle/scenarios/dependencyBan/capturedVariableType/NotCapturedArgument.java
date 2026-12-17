package com.example.domain;

import com.example.shared.Holder;
import com.example.shared.ObjectBase;

// Control: an argument of the anonymous class creation is evaluated around the class, so it is not captured, and
// the constructor of the anonymous class takes the parameter type of ObjectBase(Object).
public class NotCapturedArgument {
    Object create() {
        var infra = Holder.get();
        return new ObjectBase(infra) {
        };
    }
}
