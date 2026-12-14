package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// The method handle of sub() names its declaring class InfraSubApi.
public class BoundReferenceSubCall {
    Runnable use(Object value) {
        var both = (Api & InfraSubApi) value;
        return both::sub;
    }
}
