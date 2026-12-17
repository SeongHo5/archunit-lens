package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.Api;

// InfraSubApi extends Api, yet javac keeps both written bounds: the erasure is Api, which declares call().
public class RedundantCastCall {
    void use(Object value) {
        ((Api & InfraSubApi) value).call();
    }
}
