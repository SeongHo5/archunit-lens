package com.example.domain;

import com.example.shared.Mark;

// javac records the repeated annotation as its container Marks, whose default origin names InfraOrigin.
@Mark
@Mark
public class RepeatedMark {
}
