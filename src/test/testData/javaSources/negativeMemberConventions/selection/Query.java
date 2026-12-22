package com.example;
class Query implements com.example.QueryModel {
    @com.example.Value String secret;
    @com.other.Value String sameName;
    String plain;
    public void setName() {}
    public void getName() {}
}
class NotSelected { public void setIgnored() {} }
