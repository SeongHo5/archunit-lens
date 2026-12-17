package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

import java.util.function.Supplier;

// javac compiles a method reference to clone() of an array into a lambda that calls it on Api[], the erasure of T[] for the
// written Api & InfraSubApi.
public class ArrayCloneReferenceCall {
    Supplier<Object> use(Object value) {
        var all = Factory.arr((Api & InfraSubApi) value);
        return all::clone;
    }
}
