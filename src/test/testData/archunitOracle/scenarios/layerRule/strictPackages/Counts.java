package com.example.app;

// The source names no class of the JDK, but javac calls Integer.valueOf(int).
interface Counts {
    static void run(Sink sink) {
        sink.accept(sink.size());
    }
}

interface Sink {
    void accept(Integer value);

    int size();
}
