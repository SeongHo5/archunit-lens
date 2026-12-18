package com.example.app;

import com.example.infra.Infra;

// The selector of a dependency rule is evaluated on the class whose class file holds the dependency: the nested and
// the anonymous class are classes of their own, whose simple names do not end with "Service".
class OrderService {
    Infra infra;

    static class Helper {
        Infra nested;
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
                new Infra();
            }
        };
    }
}
