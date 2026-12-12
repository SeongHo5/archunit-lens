package com.example.domain;

import com.example.shared.SharedInfra;

import java.util.function.Consumer;

public class PlainBoundMethodReference {
    <T extends SharedInfra> Consumer<T> task() {
        return SharedInfra::doIt;
    }
}
