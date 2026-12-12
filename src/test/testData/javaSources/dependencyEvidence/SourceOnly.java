package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraSupport;
import com.example.infrastructure.InfraSupport.SourceMarker;
import com.example.shared.Holder;

import static com.example.infrastructure.Infra.run;

/**
 * Uses {@link Infra} and {@link InfraSupport#NAME}.
 */
@SourceMarker
class SourceOnly {
    Infra field;

    Object use() {
        Infra local = Holder.get();
        java.util.List<Infra> list = java.util.List.of();
        Object cast = (Infra) Holder.object();
        String name = InfraSupport.NAME;
        Object array = new Infra[0];
        return java.util.Collections.<Infra>emptyList();
    }
}
