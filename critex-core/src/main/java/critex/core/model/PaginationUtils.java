package critex.core.model;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Set;

/** Turns client paging input into a Spring {@link Pageable}: page size clamped, sort fields whitelisted. */
public final class PaginationUtils {

    /** Largest page a client can ask for; bigger requests are clamped to it. */
    public static final int MAX_PAGE_SIZE = 100;

    private PaginationUtils() {
    }

    /**
     * Builds a page request from client input, clamping the page size to {@link #MAX_PAGE_SIZE}
     * and accepting only the sort fields in {@code allowedSortFields}. A null {@code pageRequestParam}
     * gives the first page of 10, unsorted.
     *
     * @throws IllegalArgumentException if a sort field is not in {@code allowedSortFields} (null means none)
     */
    public static Pageable getPageRequest(PageRequestParam pageRequestParam, Set<String> allowedSortFields) {
        Pageable pageable = toPageable(pageRequestParam);
        checkSort(pageable.getSort(), allowedSortFields);
        return pageable;
    }

    /**
     * Checks every order of {@code sort} against {@code allowedSortFields} (null means none).
     *
     * @throws IllegalArgumentException for the first order whose property is not allowed
     */
    public static void checkSort(Sort sort, Set<String> allowedSortFields) {
        for (Sort.Order order : sort) {
            if (allowedSortFields == null || !allowedSortFields.contains(order.getProperty())) {
                throw new IllegalArgumentException("Sorting by '" + order.getProperty() + "' is not allowed");
            }
        }
    }

    public static Sort createSort(List<SortField> sortFields) {
        if (sortFields == null || sortFields.isEmpty()) {
            return Sort.unsorted();
        }
        return Sort.by(sortFields.stream().map(SortField::toOrder).toList());
    }

    private static Pageable toPageable(PageRequestParam pageRequestParam) {
        if (pageRequestParam == null) {
            return PageRequest.of(0, 10);
        }
        Sort sort = Sort.unsorted();
        if (pageRequestParam.getSortBy() != null && !pageRequestParam.getSortBy().isEmpty()) {
            Sort.Direction direction = "desc".equalsIgnoreCase(pageRequestParam.getSortDirection())
                    ? Sort.Direction.DESC
                    : Sort.Direction.ASC;
            sort = Sort.by(direction, pageRequestParam.getSortBy());
        } else if (pageRequestParam.getSortFields() != null && !pageRequestParam.getSortFields().isEmpty()) {
            sort = createSort(pageRequestParam.getSortFields());
        }
        int pageSize = Math.min(pageRequestParam.getPageSize(), MAX_PAGE_SIZE);
        return PageRequest.of(pageRequestParam.getPageNumber(), pageSize, sort);
    }
}
