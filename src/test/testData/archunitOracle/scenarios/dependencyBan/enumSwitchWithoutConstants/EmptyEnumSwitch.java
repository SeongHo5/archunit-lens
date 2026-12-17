package com.example.domain;

import com.example.shared.Kinds;

// So does an enum switch without any label.
public class EmptyEnumSwitch {
    void run() {
        switch (Kinds.kind()) {
        }
    }
}
