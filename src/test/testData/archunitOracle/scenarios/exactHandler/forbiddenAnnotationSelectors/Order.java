package com.example.domain;

import com.example.annotations.Aggregate;
import com.example.annotations.Transient;

@Aggregate
@Transient
public class Order {
    @Transient
    public static class Line {
    }
}
