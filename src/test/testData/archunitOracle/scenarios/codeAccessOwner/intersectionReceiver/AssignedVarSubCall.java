package com.example.access;

// The same receiver calls sub(), which only SubApi declares, so javac records SubApi.
public class AssignedVarSubCall {
    void use(Object value) {
        var both = (Api & SubApi) value;
        (both = both).sub();
    }
}
