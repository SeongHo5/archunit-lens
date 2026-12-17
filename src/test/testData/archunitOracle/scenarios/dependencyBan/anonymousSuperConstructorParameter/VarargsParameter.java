package com.example.domain;

import com.example.shared.VarargsBase;

// Without arguments, the constructor of the anonymous class still takes the array of VarargsBase(Infra...).
public class VarargsParameter {
    Object create() {
        return new VarargsBase() {
        };
    }
}
