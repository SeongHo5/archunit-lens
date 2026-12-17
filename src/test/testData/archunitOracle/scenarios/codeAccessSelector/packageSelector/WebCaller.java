package com.example.web;

import com.example.acc.Base;

public class WebCaller {
    int call() {
        return Base.sm();
    }

    Base both() {
        int read = Base.counter;
        return new Base();
    }
}
