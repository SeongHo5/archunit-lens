package com.example.app;

import com.example.util.Util;

public class LambdaBoth {
    void run() {
        Runnable reset = () -> Util.reset();
        Util.counter = 1;
        reset.run();
    }
}
