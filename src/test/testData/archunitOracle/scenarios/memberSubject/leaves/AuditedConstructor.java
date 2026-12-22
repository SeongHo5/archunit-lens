package com.example.subject;

class AuditedConstructor {
    private int open;

    @Audited
    private AuditedConstructor() {
    }

    private void open() {
    }
}
