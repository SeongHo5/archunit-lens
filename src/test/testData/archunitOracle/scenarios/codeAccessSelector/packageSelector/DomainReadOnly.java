package com.example.domain;

import com.example.acc.Base;

public class DomainReadOnly {
    int read() {
        return Base.counter;
    }
}
