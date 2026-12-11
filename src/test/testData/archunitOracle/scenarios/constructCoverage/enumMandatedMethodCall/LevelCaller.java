package com.example.access;

public class LevelCaller {
    Level[] all() {
        return Level.values();
    }

    Level parse(String name) {
        return Level.valueOf(name);
    }
}
