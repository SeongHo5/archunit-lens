package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraSupport.Failure;
import com.example.infrastructure.InfraSupport.Marker;
import com.example.shared.Holder;

import java.util.List;
import java.util.function.Supplier;

@Marker
class Locations extends Infra {
    List<Infra> infras;

    <T extends Infra> Infra convert(Infra source) throws Failure {
        Holder.get().doIt();
        String name = Holder.get().name;
        Infra.created = source;
        Supplier<Infra> factory = Infra::new;
        Runnable task = source::doIt;
        Object created = new Infra();
        boolean check = source instanceof Infra;
        Class<?> type = Infra.class;
        return source;
    }
}
