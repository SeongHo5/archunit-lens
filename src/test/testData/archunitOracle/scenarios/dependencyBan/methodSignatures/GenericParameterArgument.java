package com.example.domain;

import com.example.infrastructure.Infra;

import java.util.List;

public class GenericParameterArgument {
    void takeAll(List<? extends Infra> infras) {
    }
}
