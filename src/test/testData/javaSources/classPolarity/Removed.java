package com.example.polarity.removed;

class Removed {
    private static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            Object removed = new Object() {
            };
            class RemovedLocal {
                class RemovedStep {
                }
            }
            @Internal
            class RemovedUndecided {
            }
        }
        if (!DEBUG) {
            Object kept = new Thread() {
            };
            class KeptLocal {
                class KeptStep {
                }
            }
            @Internal
            class KeptUndecided {
            }
        }
    }
}
