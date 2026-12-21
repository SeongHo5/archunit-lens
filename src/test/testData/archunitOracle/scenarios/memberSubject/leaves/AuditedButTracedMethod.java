package com.example.subject;

class AuditedButTracedMethod {
    @Audited
    private int open;

    @Audited
    private AuditedButTracedMethod() {
    }

    @Traced
    private void open() {
    }
}
