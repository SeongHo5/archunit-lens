package com.example.subject;

class TracedMembers {
    @Traced
    private int open;

    @Traced
    private TracedMembers() {
    }

    @Traced
    private void open() {
    }
}
