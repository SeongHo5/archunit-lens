package com.example.names;

public class OrderService<T> {
    interface Port {
    }

    enum Mode {
        FAST {
        },
        SLOW
    }

    record Line(int amount) {
    }

    protected static class ServiceHelper {
    }

    private class InnerService {
    }

    class Generic<U> {
        class InnerOfGeneric {
        }
    }

    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    Object local() {
        class LocalService {
            class InnerOfLocal {
            }
        }
        return new LocalService();
    }
}
