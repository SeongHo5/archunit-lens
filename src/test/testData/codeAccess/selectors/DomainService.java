package com.example.domain;

import com.example.acc.Base;

public class DomainService {
    int call() {
        return Base.sm(); // domain-call
    }

    Base create() {
        return new Base(1); // domain-construct
    }
}
