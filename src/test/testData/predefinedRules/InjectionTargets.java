package com.example.service;

import jakarta.annotation.Resource;
import javax.inject.Inject;
import org.springframework.beans.factory.annotation.Autowired;

public class InjectionTargets {
    @Autowired
    private Object repository;

    @Inject
    private Object clock;

    @Resource
    private Object dataSource;

    @Deprecated
    private Object plain;
}

class ConstructorInjected {
    private final Object repository;

    @Autowired
    ConstructorInjected(Object repository) {
        this.repository = repository;
    }

    @Inject
    void setClock(Object clock) {
    }
}
