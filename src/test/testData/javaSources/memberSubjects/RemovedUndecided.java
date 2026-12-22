package com.example.member.annotated;

public class RemovedUndecided {
    static final boolean DEBUG = false;

    void run() {
        if (DEBUG) {
            class Removed {
                @Audited int removed;
            }
        } else {
            class Kept {
                @Audited int kept;
            }
        }
    }
}
