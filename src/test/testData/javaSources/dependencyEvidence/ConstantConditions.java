package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Flags;
import com.example.shared.Holder;

class ConstantConditions {
    static final boolean DEBUG = false;
    static final boolean QUIET = true;
    static boolean verbose;

    void branches() {
        if (DEBUG) {
            Infra.run();
            Runnable task = Infra::run;
            new Runnable() {
                @Override
                public void run() {
                    Infra.run();
                }
            };
        } else {
            Holder.get().doIt();
        }
        if (Flags.DISABLED && Holder.get() != null) {
            new Infra();
        }
        if (verbose) {
            Infra.created = null;
        }
    }

    Object operands(Object value) {
        Object type = DEBUG ? Infra.class : null;
        Object kept = DEBUG ? null : Holder.get().name;
        boolean checked = DEBUG && value instanceof Infra;
        boolean shortened = QUIET || Holder.get().name == null;
        boolean right = value instanceof Infra && DEBUG;
        return type;
    }
}
