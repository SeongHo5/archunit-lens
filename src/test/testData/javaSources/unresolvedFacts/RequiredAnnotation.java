package com.example.svcx;

@Marker
class UnresolvedMarker {}

@Missing
class UnrelatedUnresolved {}

@com.example.shared.Marker
class ResolvedMarker {}

class NoMarker {}
