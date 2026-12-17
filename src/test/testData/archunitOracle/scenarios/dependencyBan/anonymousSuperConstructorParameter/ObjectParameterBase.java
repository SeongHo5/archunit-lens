package com.example.domain;

import com.example.shared.Holder;
import com.example.shared.ObjectBase;

// Control: the constructor of the anonymous class takes the parameter types of ObjectBase(Object), not the types of
// the arguments.
public class ObjectParameterBase {
    Object create() {
        return new ObjectBase(Holder.get()) {
        };
    }
}
