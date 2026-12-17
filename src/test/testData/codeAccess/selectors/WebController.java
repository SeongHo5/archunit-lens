package com.example.web;

import com.example.acc.Base;

public class WebController {
    int call() {
        return Base.sm(); // web-call
    }

    Base create() {
        return new Base(1); // web-construct
    }
}
