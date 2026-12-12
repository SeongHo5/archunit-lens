package com.example.inherit;

public class Inherit {
}

interface SubApi extends com.example.inherit.Api {
}

class Child extends com.example.inherit.Base {
}

class Unrelated {
}

class Generated extends com.example.missing.Missing {
}

@interface Marker {
}

@interface Tag {
}
