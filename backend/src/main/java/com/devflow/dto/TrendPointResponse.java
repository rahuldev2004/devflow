package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * One day of the activity chart.
 *
 * <p>Every day in the window appears, including the ones with no activity. A chart
 * built from only the non-zero days draws a straight line between last Tuesday and
 * this Thursday and makes a quiet week look like a busy one.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrendPointResponse {

    private LocalDate date;
    private long count;

    public static TrendPointResponse of(LocalDate date, long count) {
        return TrendPointResponse.builder().date(date).count(count).build();
    }
}
