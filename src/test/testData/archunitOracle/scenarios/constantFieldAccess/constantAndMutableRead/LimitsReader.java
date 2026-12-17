package com.example.constants;

public class LimitsReader {
    boolean exceeded() {
        return Limits.current > Limits.MAX;
    }
}
