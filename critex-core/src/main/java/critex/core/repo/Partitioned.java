package critex.core.repo;

import java.lang.annotation.*;

/**
 * Marks an entity whose table is partitioned by month on a date attribute. Every read
 * through {@link SpecQuery} on such an entity must bound that attribute from below and from above in
 * the main AND filter of its condition, or it fails with {@link IllegalArgumentException}.
 *
 * <pre>{@code
 * @Entity
 * @Partitioned(by = "createdAt")
 * class AuditLog { ... }
 * }</pre>
 */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Partitioned {

    /** The name of the date attribute the table is partitioned by. */
    String by();
}
