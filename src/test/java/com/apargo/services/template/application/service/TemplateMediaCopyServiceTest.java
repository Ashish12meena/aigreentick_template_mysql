package com.apargo.services.template.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.apargo.services.template.api.request.SyncTemplateRequest;
import com.apargo.services.template.application.dto.client.AccessTokenIdentifier;
import com.apargo.services.template.application.dto.client.FacebookApiResponse;
import com.apargo.services.template.application.mapper.TemplateSyncMapper;
import com.apargo.services.template.application.port.out.FacebookTemplateSyncPort;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.common.util.helper.FacebookJsonMapper;
import com.apargo.services.template.domain.enums.CardComponentFormat;
import com.apargo.services.template.domain.enums.CardComponentType;
import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCard;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCardComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.service.TemplateCommandService;
import com.apargo.services.template.domain.service.TemplateQueryService;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * A template created through our API stores Meta's upload handle, which cannot be downloaded, so
 * it never had a copy of its header media and campaigns without an attachment were refused. The
 * copy reads Meta's approved template instead.
 */
class TemplateMediaCopyServiceTest {

    private static final String STORED_URL = "https://storage.example/org-5/header.jpg";

    private final TemplateQueryService queryService = mock(TemplateQueryService.class);
    private final TemplateCommandService commandService = mock(TemplateCommandService.class);
    private final WabaCredentialPort credentialPort = mock(WabaCredentialPort.class);
    private final FacebookTemplateSyncPort facebookPort = mock(FacebookTemplateSyncPort.class);
    private final MediaSyncService mediaSyncService = mock(MediaSyncService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

    private final TemplateMediaCopyService service = new TemplateMediaCopyService(
            queryService, commandService, credentialPort, facebookPort, new TemplateSyncMapper(),
            mediaSyncService, txManager, Runnable::run);

    /** URLs MediaSyncService was asked to download, i.e. what it found as each slot's source. */
    private final List<String> downloadedFrom = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        AccessTokenIdentifier token = new AccessTokenIdentifier();
        token.setAccessToken("token");
        when(credentialPort.getWhatsappAccountWabaAccessToken(anyString(), any())).thenReturn(token);

        // Stand-in for download + re-host: every slot with a downloadable source gets a stored URL.
        doAnswer(inv -> {
            WhatsappTemplate copy = inv.getArgument(0);
            for (WhatsappTemplateComponent comp : copy.getComponents()) {
                if (comp.getMediaHandle() != null) {
                    downloadedFrom.add(comp.getMediaHandle());
                    comp.setMediaUrl(STORED_URL);
                }
                if (comp.getCarouselCards() != null) {
                    for (WhatsappTemplateCarouselCard card : comp.getCarouselCards()) {
                        for (WhatsappTemplateCarouselCardComponent cc : card.getCardComponents()) {
                            if (cc.getMediaHandle() != null) {
                                downloadedFrom.add(cc.getMediaHandle());
                                cc.setMediaUrl("https://storage.example/card-" + card.getCardIndex() + ".jpg");
                            }
                        }
                    }
                }
            }
            return null;
        }).when(mediaSyncService).resolveMediaForTemplate(any(), anyLong(), anyLong(), anyString());
    }

    @Test
    void anApprovedApiCreatedTemplateGetsItsHeaderCopiedFromMeta() throws Exception {
        WhatsappTemplate stored = headerTemplate(null);
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);
        metaReturns("""
                {"data":[
                  {"id":"other","name":"testing_6_x","language":"en","status":"APPROVED","category":"MARKETING",
                   "components":[{"type":"BODY","text":"no"}]},
                  {"id":"meta-6","name":"testing_6","language":"en","status":"APPROVED","category":"MARKETING",
                   "components":[
                     {"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://scontent.whatsapp.net/v/h.jpg"]}},
                     {"type":"BODY","text":"Hello"}]}
                ]}""");

        int filled = service.copy(3692L, 798L, null);

        assertThat(filled).isEqualTo(1);
        assertThat(downloadedFrom).containsExactly("https://scontent.whatsapp.net/v/h.jpg");
        assertThat(header(stored).getMediaUrl()).isEqualTo(STORED_URL);
        verify(commandService).save(stored);
    }

    @Test
    void aTemplateThatAlreadyHasItsCopyIsLeftAloneWithoutCallingMeta() {
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(headerTemplate("https://already"));

        assertThat(service.copy(3692L, 798L, null)).isZero();

        verify(facebookPort, never()).getAllTemplates(any(), any(), any(), any(), any(), any(), any(), any());
        verify(commandService, never()).save(any());
    }

    @Test
    void aSlotFilledWhileTheCopyRanIsNotOverwritten() throws Exception {
        WhatsappTemplate atStart = headerTemplate(null);
        WhatsappTemplate atWrite = headerTemplate("https://written-meanwhile");
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(atStart, atWrite);

        int filled = service.copy(3692L, 798L, metaId -> metaTemplate("""
                {"id":"meta-6","name":"testing_6","language":"en","status":"APPROVED","category":"MARKETING",
                 "components":[{"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://scontent/h.jpg"]}}]}"""));

        assertThat(filled).isZero();
        assertThat(header(atWrite).getMediaUrl()).isEqualTo("https://written-meanwhile");
        verify(commandService, never()).save(any());
    }

    @Test
    void carouselCardsAreMatchedByCardIndex() throws Exception {
        WhatsappTemplate stored = carouselTemplate();
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);

        int filled = service.copy(3692L, 798L, metaId -> metaTemplate("""
                {"id":"meta-6","name":"testing_6","language":"en","status":"APPROVED","category":"MARKETING",
                 "components":[
                   {"type":"BODY","text":"Cards"},
                   {"type":"CAROUSEL","cards":[
                     {"components":[{"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://scontent/c0.jpg"]}},
                                    {"type":"BODY","text":"zero"}]},
                     {"components":[{"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://scontent/c1.jpg"]}},
                                    {"type":"BODY","text":"one"}]}]}]}"""));

        assertThat(filled).isEqualTo(2);
        List<WhatsappTemplateCarouselCard> cards = stored.getComponents().get(1).getCarouselCards();
        assertThat(cards.get(0).getCardComponents().get(0).getMediaUrl()).isEqualTo("https://storage.example/card-0.jpg");
        assertThat(cards.get(1).getCardComponents().get(0).getMediaUrl()).isEqualTo("https://storage.example/card-1.jpg");
    }

    @Test
    void theSyncBackfillUsesTheTemplatesItAlreadyFetched() throws Exception {
        WhatsappTemplate stored = headerTemplate(null);
        when(queryService.findApprovedIdsMissingMediaCopy(798L, "waba-1")).thenReturn(List.of(3692L));
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);
        SyncTemplateRequest onMeta = metaTemplate("""
                {"id":"meta-6","name":"testing_6","language":"en","status":"APPROVED","category":"MARKETING",
                 "components":[{"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://scontent/h.jpg"]}}]}""");

        assertThat(service.copyMissingForProject(798L, "waba-1", List.of(onMeta))).isEqualTo(1);

        assertThat(header(stored).getMediaUrl()).isEqualTo(STORED_URL);
        verify(facebookPort, never()).getAllTemplates(any(), any(), any(), any(), any(), any(), any(), any());
    }

    // ── Authentication text ──

    /** Meta's real answer for an en template with a 10 minute expiry (dev, 2026-12-15). */
    private static final String AUTH_ON_META = """
            {"id":"meta-6","name":"testing_6","language":"en","status":"APPROVED","category":"AUTHENTICATION",
             "components":[
               {"type":"BODY","text":"*{{1}}* is your verification code. For your security, do not share this code.",
                "add_security_recommendation":true,"example":{"body_text":[["123456"]]}},
               {"type":"FOOTER","text":"Expires in 10 minutes.","code_expiration_minutes":10},
               {"type":"BUTTONS","buttons":[{"type":"URL","text":"Copy Code",
                "url":"https://www.whatsapp.com/otp/code/?otp_type=COPY_CODE&code=otp{{1}}"}]}]}""";

    @Test
    void anApprovedAuthenticationTemplateGetsTheTextMetaWrote() throws Exception {
        WhatsappTemplate stored = authTemplate(null, null);
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);
        metaReturns("{\"data\":[" + AUTH_ON_META + "]}");

        service.copyAuthTextIfApproved(stored);

        assertThat(stored.getComponents()).extracting(WhatsappTemplateComponent::getText).containsExactly(
                "*{{1}}* is your verification code. For your security, do not share this code.",
                null,
                "Expires in 10 minutes.");
        verify(commandService).save(stored);
        verify(mediaSyncService, never()).resolveMediaForTemplate(any(), anyLong(), anyLong(), anyString());
    }

    @Test
    void authenticationTextAlreadyStoredIsKept() {
        WhatsappTemplate stored = authTemplate("kept", null);
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);

        assertThat(service.copy(3692L, 798L, metaId -> metaTemplate(AUTH_ON_META))).isEqualTo(1);

        assertThat(stored.getComponents()).extracting(WhatsappTemplateComponent::getText)
                .containsExactly("kept", null, "Expires in 10 minutes.");
    }

    @Test
    void onlyAnApprovedAuthenticationTemplateIsCopiedFromMetasDirectAnswer() {
        WhatsappTemplate pending = authTemplate(null, null);
        pending.setStatus(TemplateStatus.PENDING);
        service.copyAuthTextIfApproved(pending);

        WhatsappTemplate marketing = headerTemplate(null);
        marketing.setCategory(TemplateCategory.MARKETING);
        service.copyAuthTextIfApproved(marketing);

        verify(queryService, never()).getDetailByIdAndProject(anyLong(), anyLong());
    }

    @Test
    void aMissingBodyTextOfAnotherCategoryIsNotTouched() {
        WhatsappTemplate stored = authTemplate(null, null);
        stored.setCategory(TemplateCategory.UTILITY);
        when(queryService.getDetailByIdAndProject(3692L, 798L)).thenReturn(stored);

        assertThat(service.copy(3692L, 798L, metaId -> metaTemplate(AUTH_ON_META))).isZero();
        verify(commandService, never()).save(any());
    }

    // ── Fixtures ──

    /** As our create API stores it: settings only, BODY / BUTTONS / FOOTER. */
    private static WhatsappTemplate authTemplate(String bodyText, String footerText) {
        WhatsappTemplate t = base();
        t.setCategory(TemplateCategory.AUTHENTICATION);
        WhatsappTemplateComponent body = new WhatsappTemplateComponent();
        body.setComponentType(ComponentType.BODY);
        body.setAddSecurityRecommendation(true);
        body.setText(bodyText);
        WhatsappTemplateComponent buttons = new WhatsappTemplateComponent();
        buttons.setComponentType(ComponentType.BUTTONS);
        WhatsappTemplateComponent footer = new WhatsappTemplateComponent();
        footer.setComponentType(ComponentType.FOOTER);
        footer.setCodeExpirationMinutes(10);
        footer.setText(footerText);
        t.setComponents(new ArrayList<>(List.of(body, buttons, footer)));
        return t;
    }

    private void metaReturns(String json) throws Exception {
        JsonNode body = FacebookJsonMapper.mapper().readTree(json);
        when(facebookPort.getAllTemplates(eq("waba-1"), eq("token"), any(), any(), any(),
                eq(Optional.of("testing_6")), any(), any()))
                .thenReturn(FacebookApiResponse.success(body, 200));
    }

    private static SyncTemplateRequest metaTemplate(String json) {
        try {
            return FacebookJsonMapper.mapper().readValue(json, SyncTemplateRequest.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** As our create API stores it: Meta's upload handle, no copy. */
    private static WhatsappTemplate headerTemplate(String mediaUrl) {
        WhatsappTemplate t = base();
        WhatsappTemplateComponent header = new WhatsappTemplateComponent();
        header.setComponentType(ComponentType.HEADER);
        header.setFormat(ComponentFormat.IMAGE);
        header.setMediaUrl(mediaUrl);
        WhatsappTemplateComponent body = new WhatsappTemplateComponent();
        body.setComponentType(ComponentType.BODY);
        body.setText("Hello");
        t.setComponents(new ArrayList<>(List.of(header, body)));
        return t;
    }

    private static WhatsappTemplate carouselTemplate() {
        WhatsappTemplate t = base();
        WhatsappTemplateComponent body = new WhatsappTemplateComponent();
        body.setComponentType(ComponentType.BODY);
        WhatsappTemplateComponent carousel = new WhatsappTemplateComponent();
        carousel.setComponentType(ComponentType.CAROUSEL);
        List<WhatsappTemplateCarouselCard> cards = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            WhatsappTemplateCarouselCard card = new WhatsappTemplateCarouselCard();
            card.setCardIndex(i);
            WhatsappTemplateCarouselCardComponent cc = new WhatsappTemplateCarouselCardComponent();
            cc.setComponentType(CardComponentType.HEADER);
            cc.setFormat(CardComponentFormat.IMAGE);
            card.setCardComponents(new ArrayList<>(List.of(cc)));
            cards.add(card);
        }
        carousel.setCarouselCards(cards);
        t.setComponents(new ArrayList<>(List.of(body, carousel)));
        return t;
    }

    private static WhatsappTemplate base() {
        WhatsappTemplate t = new WhatsappTemplate();
        t.setId(3692L);
        t.setOrganizationId(5L);
        t.setProjectId(798L);
        t.setWabaId("waba-1");
        t.setName("testing_6");
        t.setLanguage("en");
        t.setStatus(TemplateStatus.APPROVED);
        t.setMetaTemplateId("meta-6");
        return t;
    }

    private static WhatsappTemplateComponent header(WhatsappTemplate t) {
        return t.getComponents().stream()
                .filter(c -> c.getComponentType() == ComponentType.HEADER)
                .findFirst().orElseThrow();
    }
}
