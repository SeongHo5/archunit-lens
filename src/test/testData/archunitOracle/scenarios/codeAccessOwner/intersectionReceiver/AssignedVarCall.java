package com.example.access;

// The assignment has the written type Api & SubApi of the variable, so the erasure is Api, which declares call().
public class AssignedVarCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        (both = both).call();
    }
}
