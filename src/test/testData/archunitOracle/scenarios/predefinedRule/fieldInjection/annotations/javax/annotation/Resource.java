package javax.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

// Stands in for javax.annotation.Resource, which ArchUnit names by its qualified name only.
@Retention(RetentionPolicy.RUNTIME)
public @interface Resource {
}
