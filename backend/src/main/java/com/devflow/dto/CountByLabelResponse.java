package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One bar of a breakdown chart: a label and how many.
 *
 * <p>Used for every {@code group by} the analytics endpoints return - severity,
 * category, pull request state. A shared shape rather than one DTO per breakdown,
 * because the frontend draws them all with the same component and a chart that has
 * to know whether its field is called {@code severity} or {@code category} is a
 * chart that gets copied four times.
 *
 * <p>{@link #label} is the enum name as a string, not the enum. The set of
 * severities is stable; the set of things this DTO describes is not, and typing the
 * field to one enum would mean a second DTO the first time something groups by
 * language or by author.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CountByLabelResponse {

    private String label;
    private long count;

    /**
     * From a two-column {@code group by} row.
     *
     * <p>Tolerates a null in the first column, which happens for real: a nullable
     * grouped column produces a row rather than being skipped, and letting that
     * through as a null label breaks the chart's legend instead of the query.
     */
    public static CountByLabelResponse of(Object label, Object count) {
        return CountByLabelResponse.builder()
                .label(label == null ? "UNKNOWN" : String.valueOf(label))
                .count(count instanceof Number number ? number.longValue() : 0L)
                .build();
    }
}
