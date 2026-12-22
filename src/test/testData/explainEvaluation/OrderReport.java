package com.example.order;

class OrderReport {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            class RemovedLoader {
                void load() {
                }
            }
        } else {
            class KeptLoader {
                void load() {
                }
            }
        }
    }
}
