package com.apargo.services.template.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.apargo.services.template.api.request.TemplateShortLinkRequestDto;
import com.apargo.services.template.common.exception.DuplicateResourceException;
import com.apargo.services.template.common.exception.InvalidTemplateStateException;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateShortLink;
import com.apargo.services.template.domain.repository.WhatsappTemplateShortLinkRepository;

/** Doc 84 §4.3–4.5: who may hold a link, when links change, and which may be deleted. */
class ShortLinkAttachmentServiceTest {

    private static final String A = "aaaaaaaa-0000-4000-8000-000000000001";
    private static final String B = "bbbbbbbb-0000-4000-8000-000000000002";
    private static final String C = "cccccccc-0000-4000-8000-000000000003";

    private final WhatsappTemplateShortLinkRepository repository = mock(WhatsappTemplateShortLinkRepository.class);
    private final ShortLinkAttachmentService service = new ShortLinkAttachmentService(repository);

    // ── in use ──────────────────────────────────────────────────────────────

    @Test
    void aLinkOnAnotherTemplateIsRefused() {
        when(repository.findByShortLinkIdIn(anyCollection())).thenReturn(List.of(rowOn(template(7L), -1, 0, A, "A1")));

        assertThatThrownBy(() -> service.ensureNotInUse(List.of(link(-1, 0, A, "A1")), null))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining(A);
        assertThatThrownBy(() -> service.ensureNotInUse(List.of(link(-1, 0, A, "A1")), 8L))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void aTemplatesOwnLinkIsNotInUse() {
        when(repository.findByShortLinkIdIn(anyCollection())).thenReturn(List.of(rowOn(template(7L), -1, 0, A, "A1")));

        assertThatCode(() -> service.ensureNotInUse(List.of(link(-1, 0, A, "A1")), 7L)).doesNotThrowAnyException();
    }

    // ── create ──────────────────────────────────────────────────────────────

    @Test
    void attachAddsOneRowPerLinkWithTheTemplatesProject() {
        WhatsappTemplate t = template(null);
        service.attach(t, List.of(link(-1, 0, A.toUpperCase(), "A1"), link(2, 1, B, "C2")));

        assertThat(t.getShortLinks()).hasSize(2);
        WhatsappTemplateShortLink first = t.getShortLinks().get(0);
        assertThat(first.getTemplate()).isSameAs(t);
        assertThat(first.getProjectId()).isEqualTo(101L);
        assertThat(first.getShortLinkId()).isEqualTo(A);
        assertThat(t.getShortLinks().get(1).isAt(2, 1)).isTrue();
        assertThat(t.isClickTracked()).isTrue();
    }

    // ── draft update ────────────────────────────────────────────────────────

    @Test
    void aDraftKeepsUnchangedLinksReleasesDroppedOnesAndAddsNewOnes() {
        WhatsappTemplate draft = template(5L);
        draft.setStatus(TemplateStatus.DRAFT);
        draft.addShortLink(rowOn(draft, -1, 0, A, "A1"));
        draft.addShortLink(rowOn(draft, -1, 1, B, "B1"));
        WhatsappTemplateShortLink kept = draft.getShortLinks().get(0);
        AtomicInteger flushes = new AtomicInteger();

        List<String> released = service.replaceOnDraft(draft,
                List.of(link(-1, 0, A, "A1"), link(-1, 1, C, "C1")), flushes::incrementAndGet);

        assertThat(released).containsExactly(B);
        assertThat(flushes).hasValue(1);
        assertThat(draft.getShortLinks()).hasSize(2);
        assertThat(draft.getShortLinks().get(0)).isSameAs(kept);
        assertThat(draft.getShortLinks().get(1).getShortLinkId()).isEqualTo(C);
    }

    @Test
    void anUnchangedDraftNeitherReleasesNorFlushes() {
        WhatsappTemplate draft = template(5L);
        draft.setStatus(TemplateStatus.DRAFT);
        draft.addShortLink(rowOn(draft, -1, 0, A, "A1"));
        AtomicInteger flushes = new AtomicInteger();

        assertThat(service.replaceOnDraft(draft, List.of(link(-1, 0, A, "A1")), flushes::incrementAndGet)).isEmpty();
        assertThat(flushes).hasValue(0);
    }

    @Test
    void turningTrackingOffOnADraftReleasesEveryLink() {
        WhatsappTemplate draft = template(5L);
        draft.setStatus(TemplateStatus.DRAFT);
        draft.addShortLink(rowOn(draft, -1, 0, A, "A1"));

        assertThat(service.replaceOnDraft(draft, null, () -> { })).containsExactly(A);
        assertThat(draft.isClickTracked()).isFalse();
    }

    @Test
    void onlyADraftsLinksChange() {
        WhatsappTemplate approved = template(5L);
        approved.setStatus(TemplateStatus.APPROVED);

        assertThatThrownBy(() -> service.replaceOnDraft(approved, List.of(), () -> { }))
                .isInstanceOf(InvalidTemplateStateException.class);
    }

    // ── edit ────────────────────────────────────────────────────────────────

    @Test
    void aTrackedTemplateCannotBeEdited() {
        when(repository.existsByTemplateId(5L)).thenReturn(true);

        assertThatThrownBy(() -> service.ensureEditable(5L, null))
                .isInstanceOf(InvalidTemplateStateException.class)
                .hasMessageContaining("cannot be edited");
    }

    @Test
    void trackingCannotBeAddedByAnEdit() {
        when(repository.existsByTemplateId(5L)).thenReturn(false);

        assertThatThrownBy(() -> service.ensureEditable(5L, List.of(link(-1, 0, A, "A1"))))
                .isInstanceOf(InvalidTemplateStateException.class);
        assertThatCode(() -> service.ensureEditable(5L, List.of())).doesNotThrowAnyException();
    }

    // ── delete ──────────────────────────────────────────────────────────────

    @ParameterizedTest
    @EnumSource(value = TemplateStatus.class, names = { "DRAFT", "FAILED", "REJECTED" })
    void aNeverSentTemplateReleasesItsLinks(TemplateStatus status) {
        WhatsappTemplate t = template(5L);
        t.setStatus(status);
        t.addShortLink(rowOn(t, -1, 0, A, "A1"));

        assertThat(service.releasableOnDelete(t)).containsExactly(A);
    }

    @ParameterizedTest
    @EnumSource(value = TemplateStatus.class, names = { "DRAFT", "FAILED", "REJECTED" },
            mode = EnumSource.Mode.EXCLUDE)
    void aTemplateThatMayHaveBeenSentKeepsItsLinks(TemplateStatus status) {
        WhatsappTemplate t = template(5L);
        t.setStatus(status);
        t.addShortLink(rowOn(t, -1, 0, A, "A1"));

        assertThat(service.releasableOnDelete(t)).isEmpty();
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private static WhatsappTemplate template(Long id) {
        WhatsappTemplate t = new WhatsappTemplate();
        t.setId(id);
        t.setProjectId(101L);
        return t;
    }

    private static WhatsappTemplateShortLink rowOn(WhatsappTemplate t, int card, int button, String id, String code) {
        return WhatsappTemplateShortLink.builder()
                .template(t).projectId(101L).cardIndex(card).buttonIndex(button)
                .shortLinkId(id).shortCode(code).build();
    }

    private static TemplateShortLinkRequestDto link(int card, int button, String id, String code) {
        return new TemplateShortLinkRequestDto(button, card, id, code);
    }
}
