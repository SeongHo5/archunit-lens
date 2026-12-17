package com.example.injection;

// Constructor and setter injection, and fields with other annotations: no field injection.
public class OtherInjection {
    private final Object repository;

    @Deprecated
    private Object legacy;

    @org.springframework.beans.factory.annotation.Autowired
    OtherInjection(Object repository) {
        this.repository = repository;
    }

    @javax.inject.Inject
    void setLegacy(Object legacy) {
        this.legacy = legacy;
    }
}
