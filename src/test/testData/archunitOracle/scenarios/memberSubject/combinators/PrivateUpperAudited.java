package com.example.combination;

class PrivateUpperAudited {
    @Audited
    private int OPEN;

    @Audited
    private PrivateUpperAudited() {
    }

    @Audited
    private void OPEN() {
    }
}
