package com.example.domain;

import com.example.infrastructure.InfraException;
import com.example.shared.Holder;
import com.example.shared.Resource;

public class TryWithResourcesCatch {
    void use() {
        try (Resource resource = Holder.open()) {
            resource.use();
        } catch (InfraException e) {
            Holder.recover();
        }
    }
}
