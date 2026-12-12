package com.example.access;

// A receiver whose type is a type variable with an intersection bound is cast the same way.
public class TypeVariableCall {
    <T extends Base & Port> void use(T target) {
        target.ping();
    }
}
