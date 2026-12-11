package com.example.source;

import com.tngtech.archunit.PublicAPI;

@SuppressWarnings("unchecked")
class SuppressedOnly {}

@Deprecated
class DeprecatedOnly {}

@PublicAPI(usage = PublicAPI.Usage.ACCESS)
class PublicApiOnly {}
