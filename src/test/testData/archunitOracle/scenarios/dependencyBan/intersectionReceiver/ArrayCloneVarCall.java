package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// The variable has the type javac infers, Api[] for the written Api & InfraSubApi, whose clone() javac records.
public class ArrayCloneVarCall {
    Object use(Object value) {
        var all = Factory.arr((Api & InfraSubApi) value);
        return all.clone();
    }
}
