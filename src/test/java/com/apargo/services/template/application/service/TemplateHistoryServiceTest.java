package com.apargo.services.template.application.service;

import com.apargo.services.template.application.port.in.TemplateHistoryUseCase.HistoryEntry;
import com.apargo.services.template.application.port.in.TemplateHistoryUseCase.HistoryPage;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.common.exception.ResourceNotFoundException;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import com.apargo.services.template.domain.service.TemplateQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemplateHistoryServiceTest {

    private static final long TEMPLATE = 11L;
    private static final long PROJECT = 798L;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private final TemplateQueryService templates = mock(TemplateQueryService.class);
    private final TemplateStatusHistoryRepository repo = mock(TemplateStatusHistoryRepository.class);
    private final TemplateHistoryService service =
            new TemplateHistoryService(templates, repo, Clock.fixed(NOW, ZoneOffset.UTC));
    private final List<TemplateStatusHistory> rows = new ArrayList<>();

    /** The repository query, run over {@link #rows}. */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void fakeQuery() {
        when(repo.findHistoryPage(anyLong(), anyCollection(), any(), any(), any(), anyLong(), any()))
                .thenAnswer(inv -> {
                    long template = inv.getArgument(0);
                    Collection<String> types = inv.getArgument(1);
                    Instant from = inv.getArgument(2);
                    Instant to = inv.getArgument(3);
                    Instant beforeAt = inv.getArgument(4);
                    long beforeId = inv.getArgument(5);
                    Pageable page = inv.getArgument(6);
                    return rows.stream()
                            .filter(h -> h.getTemplateId() == template && types.contains(h.getChangeType()))
                            .filter(h -> !h.getChangedAt().isBefore(from) && h.getChangedAt().isBefore(to))
                            .filter(h -> h.getChangedAt().isBefore(beforeAt)
                                    || (h.getChangedAt().equals(beforeAt) && h.getId() < beforeId))
                            .sorted(Comparator.comparing(TemplateStatusHistory::getChangedAt)
                                    .thenComparing(TemplateStatusHistory::getId).reversed())
                            .limit(page.getPageSize())
                            .toList();
                });
    }

    @Test
    void pagesToTheEndWithoutDuplicatesOrGaps() {
        // 23 rows; several share a changed_at to the microsecond, so the id breaks the tie.
        for (long id = 1; id <= 23; id++) {
            Instant at = Instant.parse("2026-12-15T10:00:00.000001Z").plusSeconds(id / 3);
            rows.add(row(id, TEMPLATE, "STATUS", at));
        }
        rows.add(row(99, 12L, "STATUS", Instant.parse("2026-12-15T11:00:00Z"))); // another template

        Set<Long> seen = new HashSet<>();
        List<Long> order = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            HistoryPage page = service.history(TEMPLATE, PROJECT, null, null, null, null, cursor, 5);
            page.items().forEach(e -> {
                assertThat(seen.add(e.id())).as("duplicate %d", e.id()).isTrue();
                order.add(e.id());
            });
            if (page.nextCursor() == null) {
                assertThat(page.items()).hasSizeLessThanOrEqualTo(5);
            } else {
                assertThat(page.items()).hasSize(5);
            }
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(5);
        assertThat(order).hasSize(23).doesNotContain(99L);
        assertThat(order.get(0)).isEqualTo(23L); // newest first
        assertThat(order.get(22)).isEqualTo(1L);
    }

    @Test
    void aRowAddedWhilePagingDoesNotShiftLaterPages() {
        for (long id = 1; id <= 6; id++) {
            rows.add(row(id, TEMPLATE, "STATUS", Instant.parse("2026-12-15T10:00:00Z").plusSeconds(id)));
        }
        HistoryPage first = service.history(TEMPLATE, PROJECT, null, null, null, null, null, 3);
        rows.add(row(7, TEMPLATE, "STATUS", Instant.parse("2026-12-16T10:00:00Z")));

        HistoryPage second = service.history(TEMPLATE, PROJECT, null, null, null, null, first.nextCursor(), 3);

        assertThat(first.items()).extracting(HistoryEntry::id).containsExactly(6L, 5L, 4L);
        assertThat(second.items()).extracting(HistoryEntry::id).containsExactly(3L, 2L, 1L);
        assertThat(second.nextCursor()).isNull();
    }

    @Test
    void cursorRoundTripsToTheMicrosecond() {
        Instant at = Instant.parse("2026-12-15T10:00:00.123456Z");
        TemplateHistoryService.Cursor cursor = new TemplateHistoryService.Cursor(at, 42L);

        assertThat(TemplateHistoryService.Cursor.decode(cursor.encode())).isEqualTo(cursor);
        assertThat(cursor.encode()).doesNotContain("=", "+", "/");
    }

    @Test
    void filtersByFieldAndByDaysOfTheZone() {
        rows.add(row(1, TEMPLATE, "STATUS", Instant.parse("2026-12-14T18:29:00Z")));   // 13 Dec 23:59 IST
        rows.add(row(2, TEMPLATE, "STATUS", Instant.parse("2026-12-14T18:30:00Z")));   // 15 Dec 00:00 IST
        rows.add(row(3, TEMPLATE, "QUALITY", Instant.parse("2026-12-14T12:00:00Z")));  // 14 Dec IST
        rows.add(row(4, TEMPLATE, "STATUS", Instant.parse("2026-12-14T12:00:00Z")));   // 14 Dec IST

        HistoryPage page = service.history(TEMPLATE, PROJECT, "status", LocalDate.parse("2026-12-14"),
                LocalDate.parse("2026-12-14"), "Asia/Kolkata", null, 50);

        assertThat(page.items()).extracting(HistoryEntry::id).containsExactly(1L, 4L);
        assertThat(page.items().get(0).field()).isEqualTo("STATUS");
    }

    @Test
    void sendsTheTypesAndOpenBoundsToTheQuery() {
        service.history(TEMPLATE, PROJECT, null, null, null, null, null, 50);

        verify(repo).findHistoryPage(eq(TEMPLATE), eq(TemplateHistoryService.FIELDS),
                eq(TemplateHistoryService.EARLIEST), eq(TemplateHistoryService.LATEST),
                eq(TemplateHistoryService.LATEST), eq(Long.MAX_VALUE), eq(Pageable.ofSize(51)));
    }

    @Test
    void templateOutsideTheProjectIs404() {
        when(templates.getByIdAndProject(TEMPLATE, PROJECT)).thenThrow(
                new ResourceNotFoundException(ErrorCode.TEMPLATE_NOT_FOUND, "Template", "id", TEMPLATE));

        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, null, null, 50))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(repo, never()).findHistoryPage(anyLong(), anyCollection(), any(), any(), any(), anyLong(), any());
    }

    @Test
    void rejectsBadInput() {
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, null, null, 0))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("size:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, null, null, 101))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("size:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, "NAME", null, null, null, null, 50))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("field:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, null, "not-a-cursor!", 50))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("cursor:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, null, "MTIz", 50)) // "123"
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("cursor:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, null, null, "Mars/Base", null, 50))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("timezone:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, LocalDate.parse("2026-01-01"),
                LocalDate.parse("2026-12-01"), null, null, 50))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("to:");
        assertThatThrownBy(() -> service.history(TEMPLATE, PROJECT, null, LocalDate.parse("2026-12-01"),
                null, null, null, 50))
                .isInstanceOf(InvalidRequestException.class).hasMessageStartingWith("to:");
        verify(repo, never()).findHistoryPage(anyLong(), anyCollection(), any(), any(), any(), anyLong(), any());
    }

    private static TemplateStatusHistory row(long id, long template, String type, Instant at) {
        return TemplateStatusHistory.builder().id(id).templateId(template).projectId(PROJECT).changeType(type)
                .valueBefore("PENDING").valueAfter("APPROVED").changedAt(at).build();
    }
}
