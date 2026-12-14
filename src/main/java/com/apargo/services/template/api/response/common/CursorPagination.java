package com.apargo.services.template.api.response.common;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Cursor paging details for {@code data.pagination} (API Standard §5): no page index and no total,
 * because neither means anything on a keyset walk. {@code nextCursor} is left out on the last page
 * (the service writes non-null fields only).
 */
@Schema(description = "Cursor paging details")
public record CursorPagination(
        @Schema(description = "Page size used", example = "50") int size,
        @Schema(description = "Send as cursor for the next page; absent on the last page") String nextCursor,
        @Schema(example = "true") boolean hasNext) {

    public static CursorPagination of(int size, String nextCursor) {
        return new CursorPagination(size, nextCursor, nextCursor != null);
    }
}
