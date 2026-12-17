package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

import java.util.function.Consumer;

// javac compiles a varargs method reference into a lambda that calls callAll() on the receiver, whose erasure is
// Api, the first written bound, which declares callAll().
public class BoundVarargsReferenceCall {
    Consumer<String> use(Object value) {
        var both = (Api & InfraSubApi) value;
        return both::callAll;
    }
}
