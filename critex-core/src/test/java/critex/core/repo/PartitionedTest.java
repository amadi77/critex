package critex.core.repo;

import critex.core.model.ReportCondition;
import jakarta.persistence.Id;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PartitionedTest {

    @Partitioned(by = "createdAt")
    static class AuditLog {
        @Id
        Long id;
        LocalDate createdAt;
    }

    @SuppressWarnings("unchecked")
    private final JpaSpecificationExecutor<AuditLog> repository = mock(JpaSpecificationExecutor.class);
    private final SpecQuery<AuditLog> query = SpecQuery.of(repository, AuditLog.class);
    private final LocalDate day = LocalDate.of(2026, 1, 1);

    @Test
    void aReadWithoutBothBoundsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> query.count(new ReportCondition()));
        assertThrows(IllegalArgumentException.class, () -> query.count(new ReportCondition().addMinDate("createdAt", day)));
        assertThrows(IllegalArgumentException.class, () -> query.findById(1L));
        verifyNoInteractions(repository);
    }

    @Test
    void aReadWithBothBoundsRuns() {
        when(repository.count(any(Specification.class))).thenReturn(3L);

        assertEquals(3, query.count(new ReportCondition().addDateRange("createdAt", day, day.plusMonths(1))));
    }
}
