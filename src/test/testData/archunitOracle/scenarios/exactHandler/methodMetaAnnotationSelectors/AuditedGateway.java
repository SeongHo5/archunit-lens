package com.example.api;

import com.example.annotations.Audited;

public interface AuditedGateway {
    @Audited
    void send();
}
