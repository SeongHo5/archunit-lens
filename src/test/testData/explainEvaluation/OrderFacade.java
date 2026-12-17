package com.example.order;

import com.example.app.Service;
import com.example.legacy.Legacy;

/** @noinspection ArchUnitLens */
@Service
public class OrderFacade {
    void run() {
        Legacy.call();
    }
}
