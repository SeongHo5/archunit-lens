package com.example.ctor;

import com.example.support.Base;

public class Factory {
    private Factory() {
    }

    Runnable make(String text) {
        class Step {
            class Part {
            }

            private class Secret {
            }

            void show() {
                System.out.println(text);
            }
        }
        class DeclaredStep {
            private DeclaredStep() {
            }
        }
        interface Shape {
        }
        new Step().show();
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }

    static Object base() {
        return new Base(1) {
        };
    }

    enum Mode {
        FAST {
        }
    }
}
