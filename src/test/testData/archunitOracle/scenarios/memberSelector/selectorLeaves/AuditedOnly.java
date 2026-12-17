package com.example.selector.annotation;

public class AuditedOnly {
    @Audited
    public AuditedOnly() {
    }

    @Audited
    public static void audited() {
    }
}
