package com.example.members;

class MemberCandidates {
    @com.example.decl.SourceOnly
    String sourceField;

    @com.example.decl.RuntimeKept
    String runtimeField;

    @com.example.decl.TypeUseOnly
    String typeUseField;

    @com.example.decl.FieldAndTypeUse
    String fieldAndTypeUseField;

    @com.example.decl.SourceOnly
    String sourceMethod() { return null; }

    @com.example.decl.RuntimeKept
    String runtimeMethod() { return null; }

    @com.example.decl.TypeUseOnly
    String typeUseMethod() { return null; }

    @com.example.decl.DeclarationAndTypeUse
    String declarationAndTypeUseMethod() { return null; }
}
