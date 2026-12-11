package com.example.domain;

@com.example.decl.SourceOnly
class SourceOnlyCandidate {}

@com.example.decl.RuntimeKept
class RuntimeKeptCandidate {}

@com.example.decl.Foo
@com.example.decl.Foo
class RepeatTarget {}

@com.example.decl.Foo
class SingleTarget {}
