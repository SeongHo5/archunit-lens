package com.example.client;

import com.example.util.Util;

class Client {
    void run() {
        int count = Util.counter;
        Util.reset();
        new Util();
    }
}
