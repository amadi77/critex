package critex.core.model;

import jakarta.persistence.metamodel.Attribute;
import lombok.Getter;

/**
 * One condition: an attribute path ({@code "name"} or {@code "customer.name"}), a value and an
 * {@link Operator}. Immutable.
 */
@Getter
public final class ConditionParameter {
    private final String key;
    private final Object value;
    private final Operator operator;

    private ConditionParameter(String key, Object value, Operator operator) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("A condition needs an attribute name");
        }
        if (operator == null) {
            throw new IllegalArgumentException("Condition on '" + key + "' has no operator");
        }
        this.key = key;
        this.value = value;
        this.operator = operator;
    }

    public static ConditionParameter of(String key, Object value, Operator operator) {
        return new ConditionParameter(key, value, operator);
    }

    public static ConditionParameter of(Attribute<?, ?> attribute, Object value, Operator operator) {
        return new ConditionParameter(name(attribute), value, operator);
    }

    /** The name of a JPA metamodel attribute, with a clear error when the metamodel is not initialised. */
    static String name(Attribute<?, ?> attribute) {
        if (attribute == null) {
            throw new IllegalArgumentException(
                    "Metamodel attribute is null: the Entity_ fields are set only once the persistence unit has started");
        }
        return attribute.getName();
    }
}
