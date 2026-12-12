package com.example.domain;

import com.example.infrastructure.Infra;

import java.util.List;

public class MethodTypeParameterBoundArgument {
    <T extends List<Infra>> void bound() {
    }
}
