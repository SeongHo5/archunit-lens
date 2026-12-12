package com.example.domain;

import com.example.infrastructure.InfraSubApi;
import com.example.shared.OtherPort;
import com.example.shared.SharedPort;

// Three conjuncts in written order: the erasure SharedPort does not have call(), so javac casts to Api.
public class IntersectionCastThreeCall {
    void use(Object value) {
        ((SharedPort & OtherPort & InfraSubApi) value).call();
    }
}
