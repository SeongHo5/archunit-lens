package com.example.domain;

import com.example.acc.Base;

public class DomainBoth {
    Base both() {
        int read = Base.counter;
        return new Base();
    }
}
