package com.example.combination;

class PrivateLowerAudited {
    @Audited
    private int open;

    @Audited
    private PrivateLowerAudited() {
    }

    @Audited
    private void open() {
    }
}
