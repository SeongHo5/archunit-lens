package com.example.injection;

// One class per injection annotation of GeneralCodingRules.BE_ANNOTATED_WITH_AN_INJECTION_ANNOTATION.
public class InjectedFields {
}

class AutowiredField {
    @org.springframework.beans.factory.annotation.Autowired
    Object repository;
}

class ValueField {
    @org.springframework.beans.factory.annotation.Value
    String url;
}

class GuiceInjectField {
    @com.google.inject.Inject
    Object clock;
}

class JavaxInjectField {
    @javax.inject.Inject
    Object clock;
}

class JavaxResourceField {
    @javax.annotation.Resource
    Object dataSource;
}

class JakartaInjectField {
    @jakarta.inject.Inject
    Object clock;
}

class JakartaResourceField {
    @jakarta.annotation.Resource
    Object dataSource;
}
