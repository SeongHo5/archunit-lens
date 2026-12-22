package com.example.domain;
import com.example.infra.OldRepository;
class User {
    OldRepository one;
    OldRepository[] many;
    Object create() { return OldRepository.create(); }
}
class Hidden { User user; }
