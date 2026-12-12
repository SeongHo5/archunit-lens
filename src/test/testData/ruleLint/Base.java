package com.example.lint;

public class Base {
    public int counter;

    public void work() {
    }

    public void work(String task) {
    }

    private void hidden() {
    }

    public boolean equals(Base other) {
        return other == this;
    }

    @Override
    public String toString() {
        return "Base";
    }
}
