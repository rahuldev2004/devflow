package com.devflow.dto;

import com.devflow.entity.Severity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A rule that keeps firing, for the "top issues" table.
 *
 * <p>The point of this table is to turn a long finding list into a short work list:
 * one fix to a shared helper often clears forty findings of the same rule. That is
 * why it groups by rule rather than listing findings, and why the count is the
 * column the table sorts on.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TopRuleResponse {

    private String ruleId;
    private String title;
    private Severity severity;
    private long count;

    /** From a {@code [ruleId, title, severity, count]} row. */
    public static TopRuleResponse of(Object[] row) {
        return TopRuleResponse.builder()
                .ruleId((String) row[0])
                .title((String) row[1])
                .severity((Severity) row[2])
                .count(row[3] instanceof Number number ? number.longValue() : 0L)
                .build();
    }
}
