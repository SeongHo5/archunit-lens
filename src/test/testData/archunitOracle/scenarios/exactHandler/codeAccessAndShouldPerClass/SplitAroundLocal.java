package com.example.app;

import com.example.util.Util;

public class SplitAroundLocal {
    void run() {
        class Resetter {
            void reset() {
                Util.reset();
            }
        }
        Util.counter = 1;
        new Resetter().reset();
    }
}
