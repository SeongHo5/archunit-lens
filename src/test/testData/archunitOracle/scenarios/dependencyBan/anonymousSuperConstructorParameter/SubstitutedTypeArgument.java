package com.example.domain;

import com.example.shared.GenericBase;
import com.example.shared.SharedInfra;

// Control: the constructor of the anonymous class takes the parameter type of GenericBase<SharedInfra>, SharedInfra,
// not the erasure of the declared type variable, Infra.
public class SubstitutedTypeArgument {
    Object create(SharedInfra value) {
        return new GenericBase<SharedInfra>(value) {
        };
    }
}
