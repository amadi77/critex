package critex.core.model;

import org.springframework.core.GenericTypeResolver;

/**
 * Finds the generic type {@code T} of a subclass at runtime, also through intermediate base classes.
 *
 * @author Ahmad Reza Mokhtari
 */
public abstract class Parameterized<T> {

    private final Class<T> clazz;

    @SuppressWarnings("unchecked")
    protected Parameterized() {
        Class<?>[] arguments = GenericTypeResolver.resolveTypeArguments(getClass(), Parameterized.class);
        this.clazz = arguments == null ? null : (Class<T>) arguments[0];
    }

    /** The type {@code T}, or null when the subclass does not fix it. */
    protected Class<T> getClazz() {
        return clazz;
    }
}
