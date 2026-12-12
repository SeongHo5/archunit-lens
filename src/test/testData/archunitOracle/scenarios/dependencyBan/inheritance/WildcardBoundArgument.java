package com.example.domain;

import com.example.infrastructure.InfraPort;
import com.example.shared.Tagged;

import java.util.List;

public class WildcardBoundArgument implements Tagged<List<? super InfraPort>> {
}
