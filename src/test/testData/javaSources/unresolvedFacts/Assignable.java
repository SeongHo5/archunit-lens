package com.example.assign;

class Generated extends com.example.gen.MissingBase {}

class IndirectlyGenerated extends com.example.shared.Intermediate {}

class GenericArgument extends com.example.shared.Generic<com.example.gen.Missing> {}

class CycleA extends CycleB {}

class CycleB extends CycleA {}

class AssignableWithMissingInterface extends com.example.shared.Base implements com.example.gen.MissingApi {}

class Assignable extends com.example.shared.Base {}

class NotAssignable {}
