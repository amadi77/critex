# Critex - Dynamic Query Generator

Critex is a powerful Java library designed to simplify the generation of dynamic queries in Spring Boot applications using **Spring Data JPA Specifications**. It allows developers to build complex, filterable, and paginated queries with ease, reducing boilerplate code in the service and repository layers.

## Project Structure

The project is organized as a multi-module Maven project:

- **`critex-core`**: Contains the main library logic, including the query builder, `SpecQuery` and the base service.
- **`test-module`**: A sample Spring Boot application demonstrating how to integrate and use the `critex-core` library with entities like `User`, `Post`, and `Comment`.

## critex-core Module Features

The `critex-core` module provides a set of tools to transform DTOs or filter objects into JPA Specifications automatically.

### How It Works

1.  You describe a query with a `ReportCondition`: filters, OR groups, joins and `distinct`.
2.  `Specifications` turns it into a Spring Data `Specification` using the `CriteriaBuilder` API.
3.  `SpecQuery` runs it and enforces the safety rules below. `AbstractService` is a base class that holds a `SpecQuery` for you.

### Key Classes

| Class | Purpose |
| --- | --- |
| `SpecQuery<T>` | Lists, pages, keyset scroll, single rows, search, count, exists, projections, locked reads |
| `AbstractService<T, R>` | Base service with the same reads as protected methods |
| `ReportCondition`, `ReportFilter` | The filters: AND parameters plus any number of OR groups |
| `JoinReport` | A plain or fetch join with its own filter and child joins |
| `PageRequestParam` | Paging and sorting as a client sends it |
| `@Partitioned` | Marks an entity whose reads must have a date range |
| `LockingSpecificationExecutor<T>` | Adds a `PESSIMISTIC_WRITE` finder, used by `SpecQuery.lockById` |
| `BaseRepo` | Base class for hand-written HQL and SQL |

### Safety Rules

- **Optional and required filters.** `addEqual` and the other `add*` methods skip a null value, which suits optional filters. For a condition that must always apply, such as a tenant id, use `addRequiredEqual` or `addRequiredIn`: they throw on null.
- **Fetch is opt-in.** `JoinReport.of` and `addJoinReport` only filter. `JoinReport.fetch` and `addFetch` also load the association.
- **No in-memory paging.** A paged or limited read that fetches a collection fails.
- **Sorting is limited** to the fields you allow, and the page size to 100.
- **`LIKE` input is escaped**, so `%` and `_` in user input are plain characters.
- **OR groups are flat.** Add several with `addOrFilter`; they are joined with AND. A group inside a group is rejected.
- **Joins are copied when added**, so a shared `JoinReport` cannot carry a filter from one query to another. Changing the original afterwards throws; use the join that `addJoinReport` returns.
- **`findOne` fails** when more than one row matches.

## Usage Example

### 1. Repository

```java
public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {}
```

### 2. Service

```java
@Service
public class UserService extends AbstractService<User, UserRepository> {

    public UserService(UserRepository repository) {
        super(repository);
    }

    @Override
    protected Set<String> sortableFields() {
        return Set.of("id", "username");
    }

    public ReportCondition generateReport(UserFilter filter) {
        ReportCondition condition = new ReportCondition();
        condition.addContainsIgnoreCase("username", filter.getUsername());

        if (filter.getPostTitle() != null) {
            JoinReport posts = JoinReport.of("posts", JoinType.INNER);
            posts.getFilter().addLike("title", filter.getPostTitle());
            condition.addJoinReport(posts);
            condition.setDistinct(true); // one row per user, not one per matching post
        }
        return condition;
    }

    public Page<User> getAll(ReportCondition condition, PageRequestParam pageRequest) {
        return findAllPage(condition, pageRequest);
    }
}
```

Without the base class, create a `SpecQuery` yourself:

```java
SpecQuery<User> query = SpecQuery.of(userRepository, User.class, Set.of("username"));
```

### 3. Controller

```java
@GetMapping
public List<UserResponse> list(@ParameterObject UserFilter filter, @ParameterObject PageRequestParam pageRequest) {
    Page<User> page = userService.getAll(userService.generateReport(filter), pageRequest);
    return page.map(UserResponse::new).getContent();
}
```

### OR Groups

```java
// (username = 'ann' or username = 'bob') and (email = :a or email = :b)
new ReportCondition()
        .addOrFilter(new ReportFilter().addEqual("username", "ann").addEqual("username", "bob"))
        .addOrFilter(new ReportFilter().addEqual("email", a).addEqual("email", b));
```

## Upgrading From the First Version

- `JoinReport.of(key)` and `addJoinReport(key)` no longer fetch. Use `JoinReport.fetch(key)` or `addFetch(key)`.
- Services must override `sortableFields()` to allow sorting.
- `setDeActiveFetch` is gone: count, exists and projection queries never fetch.
- The `...EqualConditions...` methods throw on a null value instead of skipping it.

## Packaging and Dependencies

The library is packaged as a JAR and requires the following dependencies (provided by `spring-boot-starter-data-jpa`):
- Spring Data JPA
- Jakarta Persistence API
- Hibernate (or any JPA provider)
- Lombok (for boilerplate reduction)

## How to Add to Your Project

To use Critex in your own Spring Boot project:

1.  **Install to Local Maven Repository**:
    ```bash
    mvn clean install -pl critex-core
    ```

2.  **Add Dependency**:
    Add the following to your `pom.xml`:
    ```xml
    <dependency>
        <groupId>critex.core</groupId>
        <artifactId>critex-core</artifactId>
        <version>0.0.1-SNAPSHOT</version>
    </dependency>
    ```

## How to Run and Test

### Prerequisites
- Java 21 or higher
- Maven 3.9+

### Building the Project
Build the entire project and run unit tests:
```bash
mvn clean install
```

### Running the Test Module
The `test-module` is a functional Spring Boot application that uses an H2 in-memory database. You can start it using:
```bash
mvn spring-boot:run -pl test-module
```
Once running, you can access the Swagger UI to interact with the API:
`http://localhost:8080/swagger-ui.html`

### Running the Tests
```bash
mvn test
```
This runs the unit tests of `critex-core` and, in `test-module`, `SpecQueryTest` (the safety rules against H2) and the controller tests.
