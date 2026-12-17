package com.example.order;

import com.example.app.Service;
import com.example.legacy.Legacy;

@Service
public class OrderManager {
    private int count;
    final int total = 0;

    void run() {
        Legacy.call();
        Legacy.call();
        Legacy.open();
    }

    class Nested {
        void run() {
            Legacy.call();
        }
    }
}
