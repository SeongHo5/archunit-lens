package com.example.domain;

import com.example.shared.SharedInfra;

public class InheritedStaticCall {
    void use() {
        SharedInfra.run();
        SharedInfra.created = 2;
    }
}
