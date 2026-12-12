package com.example.domain;

import com.example.infrastructure.Infra;

public class MethodTypeParameterBound {
    <T extends Infra> void bound() {
    }
}
