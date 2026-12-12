package com.example.nested;

public class Holder {
    private Holder() {
    }

    void inLocal() {
        class Local {
            private Local() {
            }

            class Member {
            }

            private class Hidden {
            }

            Object use() {
                return new Hidden();
            }
        }
        new Local().use();
    }

    Object inAnonymous() {
        return new Object() {
            class Member {
            }

            private class Hidden {
            }

            Object use() {
                return new Hidden();
            }
        };
    }

    void sameNameInTwoBlocks(boolean first) {
        if (first) {
            class Step {
            }
            new Step();
        } else {
            class Step {
                private Step() {
                }
            }
            new Step();
        }
    }
}
