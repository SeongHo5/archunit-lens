package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.CyclicDefaults.First;

@First
class MutualLooping {
    Infra field;
}
