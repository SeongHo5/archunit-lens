package com.example.anon;

import com.example.support.Base;

public class AnonArgs {
    private AnonArgs() {
    }

    static Object make() {
        return new Base(1) {
        };
    }
}
