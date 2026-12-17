package javax.inject;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

// Stands in for javax.inject.Inject, which ArchUnit names by its qualified name only.
@Retention(RetentionPolicy.RUNTIME)
public @interface Inject {
}
