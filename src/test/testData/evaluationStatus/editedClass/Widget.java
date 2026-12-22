package com.partial;
import com.helper.Helper;
@Marker public class Widget {
    @Marker void other() {}
    @com.withheld.annotations.Marker void shown() {}
    void run() {
        Helper.touch();
    }
}
