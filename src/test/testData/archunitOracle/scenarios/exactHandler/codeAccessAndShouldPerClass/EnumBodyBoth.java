package com.example.app;

import com.example.util.Util;

public enum EnumBodyBoth {
    FIRST {
        @Override
        void run() {
            Util.counter = 1;
            Util.reset();
        }
    },
    SECOND;

    void run() {
    }
}
