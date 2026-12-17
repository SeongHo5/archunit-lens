package com.example.app;

import com.example.util.Util;

public class AnonymousBoth {
    Runnable task() {
        return new Runnable() {
            public void run() {
                Util.counter = 1;
            }

            void reset() {
                Util.reset();
            }
        };
    }
}
