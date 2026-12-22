package com.example.subject;

class AuditedMethod {
    private int open;

    private AuditedMethod() {
    }

    @Audited
    private void open() {
    }
}
