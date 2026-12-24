package org.open4goods.nudgerfrontapi.service.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.question.GrillQuestion;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.QuestionsProperties;
import org.open4goods.nudgerfrontapi.dto.question.GrillAnswerDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSubmitRequestDto;
import org.open4goods.nudgerfrontapi.service.exception.QuestionApiException;
import org.open4goods.services.captcha.service.HcaptchaService;
import org.open4goods.services.productrepository.question.QuestionRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;

/**
 * Unit tests of {@link QuestionService}: feature flag, captcha first, daily quota, status transitions, grill
 * validation and deletion of the visitor email after the notification.
 */
class QuestionServiceTest {

    private static final long NOW = 1_800_000_000_000L;

    private QuestionRepository repository;
    private QuestionsProperties properties;
    private HcaptchaService hcaptcha;
    private VerticalsConfigService verticals;
    private QuestionMailService mail;
    private QuestionService service;

    @BeforeEach
    void setUp() {
        repository = mock(QuestionRepository.class);
        properties = new QuestionsProperties();
        properties.setEnabled(true);
        hcaptcha = mock(HcaptchaService.class);
        verticals = mock(VerticalsConfigService.class);
        mail = mock(QuestionMailService.class);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setEnabled(true);
        when(verticals.getConfigById("lave-linge")).thenReturn(vertical);
        when(repository.save(any(QuestionRequest.class))).thenAnswer(i -> i.getArgument(0));
        service = new QuestionService(repository, properties, hcaptcha, verticals, mail);
    }

    private static QuestionSubmitRequestDto submission(String email) {
        return new QuestionSubmitRequestDto("lave-linge", "Quel lave-linge choisir pour quatre ?", email, "captcha");
    }

    private static QuestionRequest request(QuestionStatus status) {
        QuestionRequest r = new QuestionRequest();
        r.setId("id1");
        r.setTrackingToken("t".repeat(43));
        r.setVerticalId("lave-linge");
        r.setStatus(status);
        r.setEmail("visiteur@example.com");
        r.setArticleJson("{\"title\":\"T\"}");
        r.setSlug("mon-slug");
        r.setLeaseOwner("api-1");
        r.setLeaseExpiresAt(NOW + 1000);
        return r;
    }

    @Test
    void disabledFlag_everyEntryPointAnswers404() {
        properties.setEnabled(false);

        assertThatThrownBy(() -> service.submit(submission(null), "1.2.3.4", NOW)).isInstanceOfSatisfying(
                QuestionApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.track("t".repeat(43))).isInstanceOf(QuestionApiException.class);
        assertThatThrownBy(() -> service.published("lave-linge", "x")).isInstanceOf(QuestionApiException.class);
        assertThatThrownBy(() -> service.approve("id1", NOW)).isInstanceOf(QuestionApiException.class);
        verifyNoInteractions(hcaptcha, repository);
    }

    @Test
    void submit_captchaFailure_is400AndNothingElseHappens() {
        doThrow(new SecurityException("invalid-input-response")).when(hcaptcha).verifyRecaptcha(anyString(), anyString());

        assertThatThrownBy(() -> service.submit(submission(null), "1.2.3.4", NOW)).isInstanceOfSatisfying(
                QuestionApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(repository, verticals);
    }

    @Test
    void submit_storesHashedIpAndSecretToken() {
        String token = service.submit(submission("v@example.com"), "1.2.3.4", NOW);

        ArgumentCaptor<QuestionRequest> saved = ArgumentCaptor.forClass(QuestionRequest.class);
        verify(repository).save(saved.capture());
        QuestionRequest r = saved.getValue();
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+").isEqualTo(r.getTrackingToken());
        assertThat(r.getStatus()).isEqualTo(QuestionStatus.SUBMITTED);
        assertThat(r.getIpHash()).hasSize(64).doesNotContain("1.2.3.4");
        assertThat(r.getEmail()).isEqualTo("v@example.com");
    }

    @Test
    void submit_fourthQuestionOfTheDay_is429() {
        when(repository.countByIpSince(anyString(), anyLong())).thenReturn(3L);

        assertThatThrownBy(() -> service.submit(submission(null), "1.2.3.4", NOW)).isInstanceOfSatisfying(
                QuestionApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        verify(repository, never()).save(any());
    }

    @Test
    void submit_unknownVerticalOrBadLength_is400() {
        QuestionSubmitRequestDto unknown = new QuestionSubmitRequestDto("inconnu", "Quel lave-linge choisir ?", null, "c");
        QuestionSubmitRequestDto tooShort = new QuestionSubmitRequestDto("lave-linge", "court", null, "c");

        assertThatThrownBy(() -> service.submit(unknown, "ip", NOW)).isInstanceOf(QuestionApiException.class);
        assertThatThrownBy(() -> service.submit(tooShort, "ip", NOW)).isInstanceOf(QuestionApiException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void track_malformedOrUnknownToken_is404() {
        assertThatThrownBy(() -> service.track("court")).isInstanceOf(QuestionApiException.class);
        when(repository.findByTrackingToken(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.track("x".repeat(43))).isInstanceOfSatisfying(QuestionApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void answerGrill_validAnswers_moveToGrillAnswered() {
        QuestionRequest r = request(QuestionStatus.GRILL_READY);
        r.setGrill(List.of(new GrillQuestion("q1", "Budget ?", List.of("bas", "haut"), false),
                new GrillQuestion("q2", "Usage ?", List.of("a", "b", "c"), true)));
        when(repository.findByTrackingToken(r.getTrackingToken())).thenReturn(Optional.of(r));

        QuestionRequest out = service.answerGrill(r.getTrackingToken(),
                List.of(new GrillAnswerDto("q1", List.of("bas")), new GrillAnswerDto("q2", List.of("a", "c"))), NOW);

        assertThat(out.getStatus()).isEqualTo(QuestionStatus.GRILL_ANSWERED);
        assertThat(out.getGrillAnswers()).hasSize(2);
        assertThat(out.getGrillAnsweredAt()).isEqualTo(NOW);
    }

    @Test
    void answerGrill_invalidChoiceWrongStatusOrIncomplete_isRefused() {
        QuestionRequest r = request(QuestionStatus.GRILL_READY);
        r.setGrill(List.of(new GrillQuestion("q1", "Budget ?", List.of("bas", "haut"), false)));
        when(repository.findByTrackingToken(r.getTrackingToken())).thenReturn(Optional.of(r));

        assertThatThrownBy(() -> service.answerGrill(r.getTrackingToken(),
                List.of(new GrillAnswerDto("q1", List.of("inconnu"))), NOW)).isInstanceOf(QuestionApiException.class);
        assertThatThrownBy(() -> service.answerGrill(r.getTrackingToken(),
                List.of(new GrillAnswerDto("q1", List.of("bas", "haut"))), NOW)).isInstanceOf(QuestionApiException.class);
        assertThatThrownBy(() -> service.answerGrill(r.getTrackingToken(), List.of(), NOW))
                .isInstanceOf(QuestionApiException.class);

        r.setStatus(QuestionStatus.GENERATING);
        assertThatThrownBy(() -> service.answerGrill(r.getTrackingToken(),
                List.of(new GrillAnswerDto("q1", List.of("bas"))), NOW)).isInstanceOfSatisfying(QuestionApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(repository, never()).save(any());
    }

    @Test
    void approve_publishesNotifiesOnceAndDeletesTheEmailBeforeSending() {
        QuestionRequest r = request(QuestionStatus.AWAITING_REVIEW);
        when(repository.findById("id1")).thenReturn(Optional.of(r));
        when(repository.findPublished("lave-linge", "mon-slug")).thenReturn(Optional.empty());

        QuestionRequest out = service.approve("id1", NOW);

        assertThat(out.getStatus()).isEqualTo(QuestionStatus.PUBLISHED);
        assertThat(out.getPublishedAt()).isEqualTo(NOW);
        assertThat(out.getEmail()).isNull();
        assertThat(out.getLeaseOwner()).isNull();
        ArgumentCaptor<QuestionRequest> saved = ArgumentCaptor.forClass(QuestionRequest.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getEmail()).as("address already gone from the stored document").isNull();
        verify(mail).sendPublished("visiteur@example.com", "https://nudger.fr/lave-linge/questions/mon-slug", Edition.FR_FR);
    }

    @Test
    void approve_withoutEmail_sendsNothing() {
        QuestionRequest r = request(QuestionStatus.AWAITING_REVIEW);
        r.setEmail(null);
        when(repository.findById("id1")).thenReturn(Optional.of(r));

        service.approve("id1", NOW);

        verifyNoInteractions(mail);
    }

    @Test
    void approve_mailFailureStillLeavesNoAddress() {
        QuestionRequest r = request(QuestionStatus.AWAITING_REVIEW);
        when(repository.findById("id1")).thenReturn(Optional.of(r));
        when(mail.sendPublished(anyString(), anyString(), any())).thenReturn(false);

        QuestionRequest out = service.approve("id1", NOW);

        assertThat(out.getEmail()).isNull();
    }

    @Test
    void approve_refusedWhenNotAwaitingReviewOrSlugTaken() {
        QuestionRequest generating = request(QuestionStatus.GENERATING);
        when(repository.findById("id1")).thenReturn(Optional.of(generating));
        assertThatThrownBy(() -> service.approve("id1", NOW)).isInstanceOfSatisfying(QuestionApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        QuestionRequest review = request(QuestionStatus.AWAITING_REVIEW);
        QuestionRequest other = request(QuestionStatus.PUBLISHED);
        other.setId("autre");
        when(repository.findById("id1")).thenReturn(Optional.of(review));
        when(repository.findPublished("lave-linge", "mon-slug")).thenReturn(Optional.of(other));
        assertThatThrownBy(() -> service.approve("id1", NOW)).isInstanceOfSatisfying(QuestionApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(repository, never()).save(any());
    }

    @Test
    void approve_concurrentChange_is409() {
        QuestionRequest r = request(QuestionStatus.AWAITING_REVIEW);
        when(repository.findById("id1")).thenReturn(Optional.of(r));
        when(repository.save(any(QuestionRequest.class))).thenThrow(new OptimisticLockingFailureException("stale"));

        assertThatThrownBy(() -> service.approve("id1", NOW)).isInstanceOfSatisfying(QuestionApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void reject_storesReasonNotifiesAndDeletesTheEmail() {
        QuestionRequest r = request(QuestionStatus.AWAITING_REVIEW);
        when(repository.findById("id1")).thenReturn(Optional.of(r));

        QuestionRequest out = service.reject("id1", "Hors sujet", NOW);

        assertThat(out.getStatus()).isEqualTo(QuestionStatus.REJECTED);
        assertThat(out.getRejectionReason()).isEqualTo("Hors sujet", Edition.FR_FR);
        assertThat(out.getEmail()).isNull();
        verify(mail).sendRejected("visiteur@example.com", "Hors sujet", Edition.FR_FR);
    }

    @Test
    void regenerate_worksOnAwaitingReviewAndOnPublished_butNotOnRejected() {
        for (QuestionStatus status : List.of(QuestionStatus.AWAITING_REVIEW, QuestionStatus.PUBLISHED)) {
            QuestionRequest r = request(status);
            r.setRunId("run-9");
            when(repository.findById("id1")).thenReturn(Optional.of(r));

            QuestionRequest out = service.regenerate("id1", "Comparer 8 kg", NOW);

            assertThat(out.getStatus()).isEqualTo(QuestionStatus.GRILL_ANSWERED);
            assertThat(out.getRegenerationNote()).isEqualTo("Comparer 8 kg");
            assertThat(out.getRunId()).isNull();
            assertThat(out.getLeaseOwner()).isNull();
        }
        when(repository.findById("id1")).thenReturn(Optional.of(request(QuestionStatus.REJECTED)));
        assertThatThrownBy(() -> service.regenerate("id1", "n", NOW)).isInstanceOf(QuestionApiException.class);
    }

    @Test
    void retry_resetsAttemptsAndReason_andPicksTheRestartStatus() {
        QuestionRequest afterGrill = request(QuestionStatus.FAILED);
        afterGrill.setRunId("run-9");
        afterGrill.setRunAttempt(3);
        afterGrill.setFailureReason("Sortie invalide");
        afterGrill.setGrillAnswers(List.of());
        when(repository.findById("id1")).thenReturn(Optional.of(afterGrill));

        QuestionRequest out = service.retry("id1", NOW);

        assertThat(out.getStatus()).isEqualTo(QuestionStatus.GRILL_ANSWERED);
        assertThat(out.getRunAttempt()).isZero();
        assertThat(out.getFailureReason()).isNull();
        assertThat(out.getRunId()).isNull();

        QuestionRequest beforeGrill = request(QuestionStatus.FAILED);
        when(repository.findById("id2")).thenReturn(Optional.of(beforeGrill));
        assertThat(service.retry("id2", NOW).getStatus()).isEqualTo(QuestionStatus.SUBMITTED);
    }

    @Test
    void retry_refusesARequestThatHasNotFailed() {
        when(repository.findById("id1")).thenReturn(Optional.of(request(QuestionStatus.AWAITING_REVIEW)));
        assertThatThrownBy(() -> service.retry("id1", NOW)).isInstanceOf(QuestionApiException.class);
    }
}
