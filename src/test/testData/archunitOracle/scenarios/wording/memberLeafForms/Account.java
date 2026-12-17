package com.example.wording.members;

public class Account {
    public static final int LIMIT = 1;
    protected int balance;
    int count;
    private String name;

    @Audited
    public void open() {
    }

    @Audited
    @Traced
    static void close() {
    }

    @Traced
    private void secret() {
    }

    protected void audit() {
    }

    void setCount(int count) {
        this.count = count;
    }

    @Audited
    public final void lock() {
    }
}
