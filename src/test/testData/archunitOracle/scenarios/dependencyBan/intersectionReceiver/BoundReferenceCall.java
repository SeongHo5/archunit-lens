package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// A method reference without adaptation is a method handle of the declaring class Api.
public class BoundReferenceCall {
    Runnable use(Object value) {
        var both = (Api & InfraSubApi) value;
        return both::call;
    }
}
