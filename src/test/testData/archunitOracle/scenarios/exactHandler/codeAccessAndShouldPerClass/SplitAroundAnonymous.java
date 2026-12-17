package com.example.app;

import com.example.util.Util;

public class SplitAroundAnonymous {
    Runnable task() {
        Util.counter = 1;
        return new Runnable() {
            public void run() {
                Util.reset();
            }
        };
    }
}
