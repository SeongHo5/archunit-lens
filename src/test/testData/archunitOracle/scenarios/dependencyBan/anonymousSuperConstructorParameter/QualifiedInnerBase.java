package com.example.domain;

import com.example.shared.Holder;
import com.example.shared.Outer;

// The constructor of the anonymous class takes the outer instance of its inner base class as the type of the
// qualifier, InfraOuter.
public class QualifiedInnerBase {
    Outer.Inner create() {
        return Holder.infraOuter().new Inner() {
        };
    }
}
