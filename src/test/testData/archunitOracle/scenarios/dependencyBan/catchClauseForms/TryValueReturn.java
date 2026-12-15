package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;
import com.example.shared.Resource;

public class TryValueReturn {
    Resource use() {
        try {
            return Holder.open();
        } catch (InfraException e) {
            return null;
        }
    }
}
