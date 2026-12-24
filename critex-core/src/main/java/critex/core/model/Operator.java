package critex.core.model;

/**
 * Comparison operators of a {@link ConditionParameter}. {@code critex.core.repo.Specifications} builds one predicate
 * for each; an operator it cannot build fails with {@link IllegalArgumentException}.
 *
 * <p>NULL, NOT_NULL, IS_EMPTY and IS_NOT_EMPTY take no value. LIKE and the CONTAINS, STARTS_WITH and
 * ENDS_WITH variants escape {@code %}, {@code _} and {@code \} in the value.
 */
public enum Operator {
    EQUALS,
    EQUALS_IGNORE_CASE,
    LIKE,
    LIKE_IGNORE_CASE,
    GREATER_EQUALS,
    GREATER_EQUALS_TIME,
    LESS_EQUALS,
    LESS_EQUALS_TIME,
    GREATER_THAN,
    GREATER_THAN_TIME,
    LESS_THAN,
    LESS_THAN_TIME,
    NOT_EQUALS,
    IN,
    NOT_IN,
    NULL,
    NOT_NULL,
    BETWEEN,
    NOT_BETWEEN,
    STARTS_WITH,
    ENDS_WITH,
    CONTAINS,
    NOT_CONTAINS,
    STARTS_WITH_IGNORE_CASE,
    ENDS_WITH_IGNORE_CASE,
    CONTAINS_IGNORE_CASE,
    NOT_CONTAINS_IGNORE_CASE,
    IS_EMPTY,
    IS_NOT_EMPTY,
    SIZE_EQUALS,
    SIZE_GREATER_THAN,
    SIZE_LESS_THAN,
    SIZE_GREATER_EQUALS,
    SIZE_LESS_EQUALS
}
