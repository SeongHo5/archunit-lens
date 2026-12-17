package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;
import com.example.shared.Factory;

// javac infers T as the written Api & InfraSubApi, so T[] erases to Api[], whose clone() javac records.
public class ArrayCloneCall {
    Object use(Object value) {
        return Factory.arr((Api & InfraSubApi) value).clone();
    }
}
