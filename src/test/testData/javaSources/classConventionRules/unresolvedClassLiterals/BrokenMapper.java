package com.example.domain;

@com.example.missing.Required
@com.example.missing.Forbidden
class BrokenMapper {}

@com.example.Custom
interface BrokenPort {
    @com.example.Custom
    void call();
}
