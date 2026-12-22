package com.example.unnamed;

class Unnamed {
    Runnable task = new Runnable() {
        @Override
        public void run() {
            new Object() {
            };
        }
    };

    void declare() {
        class Local {
            class Part {
            }

            Object create() {
                return new Object() {
                };
            }
        }
        new Object() {
            class Part {
            }
        };
    }

    static class Member {
        Object create() {
            return new Object() {
            };
        }
    }

    enum Mode {
        PLAIN {
        }
    }
}
