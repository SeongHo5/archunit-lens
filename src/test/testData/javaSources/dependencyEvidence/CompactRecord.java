package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraSupport.Marker;

record CompactRecord(@Marker Infra first, Infra second) {
    CompactRecord {
        java.util.Objects.requireNonNull(first);
    }
}
