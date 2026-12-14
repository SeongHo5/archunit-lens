package com.example.domain;

import com.example.infrastructure.InfraBase;

// InfraBase declares no constructor; the explicit super() compiles to a call of its implicit default constructor.
public class ExplicitSuperConstructorCall extends InfraBase {
    public ExplicitSuperConstructorCall() {
        super();
    }
}
