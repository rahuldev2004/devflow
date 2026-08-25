package com.devflow.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Stable pagination envelope for API responses.
 *
 * <p>Spring's {@code PageImpl} serialises with a shape its own maintainers call
 * unstable - Boot logs a warning about it - and it leaks a {@code pageable}
 * object the frontend has no use for. This wrapper keeps the contract explicit
 * and small.
 *
 * @param <T> the response type, always a DTO, never an entity
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageResponse<T> {

    private List<T> content;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
    private boolean first;
    private boolean last;

    /** Maps a {@link Page} of entities into a page of DTOs in one step. */
    public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
        return PageResponse.<T>builder()
                .content(page.getContent().stream().map(mapper).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .first(page.isFirst())
                .last(page.isLast())
                .build();
    }

    /** For results that were assembled in memory rather than by a repository. */
    public static <T> PageResponse<T> single(List<T> content) {
        return PageResponse.<T>builder()
                .content(content)
                .page(0)
                .size(content.size())
                .totalElements(content.size())
                .totalPages(1)
                .first(true)
                .last(true)
                .build();
    }
}
