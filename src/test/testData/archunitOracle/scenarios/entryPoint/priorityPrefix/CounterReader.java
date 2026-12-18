package com.example.priority.reader;

import com.example.priority.internal.Counter;

// Reads Counter.count: breaks no_counter_reads.
public class CounterReader {
    int read(Counter counter) {
        return counter.count;
    }
}
