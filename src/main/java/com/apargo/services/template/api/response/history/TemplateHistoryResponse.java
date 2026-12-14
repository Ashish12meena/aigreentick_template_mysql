package com.apargo.services.template.api.response.history;

import com.apargo.services.template.api.response.common.CursorPagination;
import com.apargo.services.template.application.port.in.TemplateHistoryUseCase.HistoryEntry;
import com.apargo.services.template.application.port.in.TemplateHistoryUseCase.HistoryPage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/** {@code GET /api/v1/templates/{templateId}/history}: {@code {items, pagination}} (doc 98 task 3.3). */
@Schema(description = "A page of a template's changes, newest first")
public record TemplateHistoryResponse(List<Item> items, CursorPagination pagination) {

    public static TemplateHistoryResponse of(HistoryPage page) {
        return new TemplateHistoryResponse(page.items().stream().map(Item::of).toList(),
                CursorPagination.of(page.size(), page.nextCursor()));
    }

    @Schema(description = "One change")
    public record Item(
            @Schema(example = "5012") long id,
            @Schema(description = "When it was recorded, UTC", example = "2026-12-15T10:00:00.123456Z") Instant changedAt,
            @Schema(description = "STATUS, QUALITY or CATEGORY", example = "STATUS") String field,
            @Schema(description = "Absent for the template's first status", example = "PENDING") String valueBefore,
            @Schema(example = "REJECTED") String valueAfter,
            @Schema(description = "Meta's reason, when it gave one", example = "INVALID_FORMAT") String reason) {

        static Item of(HistoryEntry e) {
            return new Item(e.id(), e.changedAt(), e.field(), e.valueBefore(), e.valueAfter(), e.reason());
        }
    }
}
