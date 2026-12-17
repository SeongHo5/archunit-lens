package com.example.domain;

import com.example.shared.Bases.Generic;
import com.example.shared.Bases.InfraTaking;
import com.example.shared.Bases.ObjectTaking;
import com.example.shared.Bridging.Sink;
import com.example.shared.Bridging.SubInfra;
import com.example.shared.Bridging.SubInfraSink;
import com.example.shared.Holder;

class Synthesized {
    static final boolean DEBUG = false;

    // The constructor of the anonymous class takes Infra, the parameter type of InfraTaking(Infra).
    Object superParameter() {
        return new InfraTaking(Holder.get()) {
        };
    }

    // The type argument replaces the type variable, so the constructor takes SubInfra, outside the banned package.
    Object substituted(SubInfra value) {
        return new Generic<SubInfra>(value) {
        };
    }

    // The anonymous class stores the captured variable in a field of its type; the first read warns.
    Runnable captured() {
        var infra = Holder.get();
        return new Runnable() {
            @Override
            public void run() {
                Object first = infra;
                Object second = infra;
            }
        };
    }

    // Only the class nested in the anonymous class reads the variable, which the anonymous class captures.
    Thread capturedForNested() {
        var nested = Holder.get();
        return new Thread() {
            @Override
            public void run() {
                new Object() {
                    final Object copy = nested;
                };
            }
        };
    }

    // An argument of the creation is evaluated around the anonymous class, so the anonymous class
    // captures nothing, and its constructor takes the Object of ObjectTaking(Object).
    Object argument() {
        var argument = Holder.get();
        return new ObjectTaking(argument) {
            final Object copy = this;
        };
    }

    Object localClasses() {
        var local = Holder.get();
        var deep = Holder.get();
        class Reader {
            Object read() {
                return local;
            }
        }
        class LocalHolder {
            Object read() {
                return new Object() {
                    final Object copy = deep;
                };
            }
        }
        return new Reader().read().equals(new LocalHolder().read());
    }

    // javac captures a variable that only code removed for a constant condition reads, so the warning is on the
    // first read that remains, or on the base type when javac removes every read.
    Runnable removedRead() {
        var removed = Holder.get();
        return new Runnable() {
            @Override
            public void run() {
                if (DEBUG) {
                    Object dead = removed;
                }
                Object live = removed;
            }
        };
    }

    Object onlyRemovedRead() {
        var onlyRemoved = Holder.get();
        return new Cloneable() {
            void use() {
                if (DEBUG) {
                    Object dead = onlyRemoved;
                }
            }
        };
    }

    // SubInfraSink.accept(SubInfra) implements Sink.accept(T), so javac writes the bridge method accept(Infra) here.
    static class InheritedBridge extends SubInfraSink implements Sink<SubInfra> {
    }
}
