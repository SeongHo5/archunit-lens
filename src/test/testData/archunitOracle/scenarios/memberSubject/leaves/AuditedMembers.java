package com.example.subject;

class AuditedMembers {
    @Audited
    private int open;

    @Audited
    private AuditedMembers() {
    }

    @Audited
    private void open() {
    }
}
