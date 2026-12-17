package com.example.web;

import com.example.acc.Aggregate;
import com.example.acc.Base;

@Aggregate
public class AggregateCounter {
    Base both() {
        int read = Base.counter; // aggregate-read
        return new Base(); // aggregate-construct
    }

    Runnable anonymous() {
        return new Runnable() {
            @Override
            public void run() {
                int read = Base.counter; // anonymous-read
                new Base(); // anonymous-construct
            }
        };
    }
}

class PlainCounter {
    Base both() {
        int read = Base.counter; // plain-read
        return new Base(); // plain-construct
    }
}
