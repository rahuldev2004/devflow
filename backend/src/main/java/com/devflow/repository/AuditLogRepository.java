package com.devflow.repository;

import com.devflow.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    /**
     * The audit log with any combination of its three filters applied.
     *
     * <p>One query with nullable parameters rather than eight derived finders. The filters
     * are independent, so deriving them means a method per combination and a branch in the
     * service picking between them - which is where the bug lives, because the branch that
     * nobody selects in testing is the one that quietly ignores a filter.
     *
     * <p>The ordering is part of the query rather than left to the caller's {@code Pageable}.
     * Paging an unordered result is undefined: rows can appear on two pages or none, and
     * for an audit trail "the entry is missing" is the worst possible way to be wrong.
     */
    @Query("""
            select a
            from AuditLog a
            where (:action is null or a.action = :action)
              and (:userId is null or a.user.id = :userId)
              and (:since is null or a.createdAt >= :since)
            order by a.createdAt desc
            """)
    Page<AuditLog> search(@Param("action") String action,
                          @Param("userId") UUID userId,
                          @Param("since") Instant since,
                          Pageable pageable);

    /**
     * Every action name that actually appears in the table, for the viewer's filter.
     *
     * <p>Read from the data rather than from a constant in the frontend. The catalogue of
     * actions lives in the {@link com.devflow.audit.Audited} annotations scattered across
     * the controllers, and a hand-maintained copy of that list is a filter that silently
     * stops offering whichever action was added last.
     */
    @Query("select distinct a.action from AuditLog a order by a.action")
    List<String> findDistinctActions();
}
