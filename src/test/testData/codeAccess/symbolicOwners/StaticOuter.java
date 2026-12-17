package com.example;

import com.example.owners.Base;

class StaticOuter extends Base {
    void run() {
        sm();
        SF = 1;
        im();
        Runnable deferred = () -> sm();
        new Thread(Integer.toString(SF)) {};
    }

    class Inner {
        void run() {
            sm();
            SF = 2;
            im();
        }
    }

    static class Nested {
        void run() {
            sm();
        }
    }
}
