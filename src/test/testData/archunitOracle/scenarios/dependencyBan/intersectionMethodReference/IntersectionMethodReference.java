package com.example.domain;

import com.example.shared.SharedInfra;

import java.io.Serializable;
import java.util.function.Consumer;

public class IntersectionMethodReference {
    <T extends SharedInfra & Serializable> Consumer<T> task() {
        return SharedInfra::doIt;
    }
}
