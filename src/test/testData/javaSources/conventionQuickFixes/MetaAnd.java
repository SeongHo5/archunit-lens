package com.example.fixes.metaand;

import com.example.fixes.Audited;
import com.example.fixes.Logged;

@Audited
@Logged
class MetaTwice {}

@Audited
class MetaOnce {}
