package org.open4goods.nudgerfrontapi.service.question;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.question.GrillAnswer;
import org.open4goods.model.question.GrillQuestion;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.open4goods.nudgerfrontapi.config.properties.QuestionsProperties;
import org.open4goods.nudgerfrontapi.dto.question.GrillAnswerDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSubmitRequestDto;
import org.open4goods.services.captcha.service.HcaptchaService;
import org.open4goods.services.productrepository.question.QuestionRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import org.open4goods.nudgerfrontapi.service.exception.QuestionApiException;

/**
 * Business rules of the visitor questions feature (ADR 0023): submission with captcha and daily quota, visitor
 * tracking and grill answers, published page reads, and the editor decisions with their one-off notification email.
 *
 * <p>Privacy rules enforced here: the visitor text, the email and the tracking token are never logged; the IP is only
 * kept as a salted hash; the email is deleted as soon as its notification was attempted.
 */
@Service
public class QuestionService {

    /** Questions are asked, answered and published on the French site only. */
    private static final Edition QUESTIONS_EDITION = Edition.FR_FR;

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionService.class);

    /** Shape of a tracking token: 32 random bytes, url-safe base64 without padding. */
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final Duration QUOTA_WINDOW = Duration.ofDays(1);

    private final QuestionRepository repository;
    private final QuestionsProperties properties;
    private final HcaptchaService hcaptchaService;
    private final VerticalsConfigService verticalsConfigService;
    private final QuestionMailService mailService;
    private final SecureRandom random = new SecureRandom();

    public QuestionService(QuestionRepository repository, QuestionsProperties properties,
            HcaptchaService hcaptchaService, VerticalsConfigService verticalsConfigService,
            QuestionMailService mailService) {
        this.repository = repository;
        this.properties = properties;
        this.hcaptchaService = hcaptchaService;
        this.verticalsConfigService = verticalsConfigService;
        this.mailService = mailService;
    }

    /**
     * Fails with 404 when the feature flag is off. Called first by every endpoint.
     */
    public void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new QuestionApiException(HttpStatus.NOT_FOUND, "Not found");
        }
    }

    // ------------------------------------------------------------------ visitor

    /**
     * Registers a question. The captcha is verified before anything else, then the vertical and the length are
     * checked, then the daily quota of the IP.
     *
     * @param request  submission
     * @param clientIp caller IP
     * @param now      current time, epoch milliseconds
     * @return the tracking token
     * @throws QuestionApiException 400 captcha or input, 429 quota exceeded
     */
    public String submit(QuestionSubmitRequestDto request, String clientIp, long now) {
        ensureEnabled();
        try {
            hcaptchaService.verifyRecaptcha(clientIp, request.captchaResponse());
        } catch (SecurityException e) {
            throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Captcha verification failed");
        }
        VerticalConfig vertical = verticalsConfigService.getConfigById(request.verticalId());
        if (vertical == null || !vertical.isEnabled()) {
            LOGGER.warn("Question refused: unknown or disabled vertical");
            throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Unknown vertical");
        }
        String text = request.question().strip();
        if (text.length() < properties.getMinQuestionLength() || text.length() > properties.getMaxQuestionLength()) {
            throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Question length out of bounds");
        }
        String ipHash = hashIp(clientIp);
        if (repository.countByIpSince(ipHash, now - QUOTA_WINDOW.toMillis()) >= properties.getDailyLimitPerIp()) {
            throw new QuestionApiException(HttpStatus.TOO_MANY_REQUESTS, "Daily question limit reached");
        }
        QuestionRequest entity = new QuestionRequest();
        entity.setId(UUID.randomUUID().toString());
        entity.setTrackingToken(newToken());
        entity.setVerticalId(request.verticalId());
        entity.setQuestion(text);
        entity.setEmail(request.email() == null || request.email().isBlank() ? null : request.email().strip());
        entity.setIpHash(ipHash);
        entity.setStatus(QuestionStatus.SUBMITTED);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        repository.save(entity);
        LOGGER.info("Question {} submitted (vertical {})", entity.getId(), entity.getVerticalId());
        return entity.getTrackingToken();
    }

    /**
     * @param token tracking token
     * @return the request, or 404 for an unknown or malformed token
     */
    public QuestionRequest track(String token) {
        ensureEnabled();
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            throw notFound();
        }
        return repository.findByTrackingToken(token).orElseThrow(QuestionService::notFound);
    }

    /**
     * Stores the visitor answers: every grill question must be answered with proposed options.
     *
     * @param token   tracking token
     * @param answers answers
     * @param now     current time, epoch milliseconds
     * @return the updated request
     * @throws QuestionApiException 404 unknown token, 409 the grill is not awaiting answers, 400 invalid answers
     */
    public QuestionRequest answerGrill(String token, List<GrillAnswerDto> answers, long now) {
        QuestionRequest request = track(token);
        if (request.getStatus() != QuestionStatus.GRILL_READY) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "The grill is not awaiting answers");
        }
        List<GrillQuestion> grill = request.getGrill() == null ? List.of() : request.getGrill();
        if (answers.size() != grill.size()) {
            throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Every grill question must be answered once");
        }
        for (GrillQuestion question : grill) {
            List<GrillAnswerDto> given = answers.stream().filter(a -> question.id().equals(a.questionId())).toList();
            if (given.size() != 1) {
                throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Every grill question must be answered once");
            }
            List<String> choices = given.get(0).choices();
            if (!question.options().containsAll(choices) || choices.stream().distinct().count() != choices.size()
                    || (!question.multiple() && choices.size() != 1)) {
                throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Invalid choice");
            }
        }
        request.setGrillAnswers(answers.stream().map(a -> new GrillAnswer(a.questionId(), List.copyOf(a.choices()))).toList());
        request.setGrillAnsweredAt(now);
        return transition(request, QuestionStatus.GRILL_ANSWERED, now);
    }

    /**
     * Published pages close to a text, to suggest before a submission.
     *
     * @param text visitor text (not logged)
     * @return published requests, best first
     */
    public List<QuestionRequest> similar(String text) {
        ensureEnabled();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return repository.findSimilarPublished(text.strip(), properties.getSimilarLimit());
    }

    // ------------------------------------------------------------------ public pages

    /**
     * @param verticalId vertical
     * @param slug       slug
     * @return the published request, 404 when none
     */
    public QuestionRequest published(String verticalId, String slug) {
        ensureEnabled();
        return repository.findPublished(verticalId, slug).orElseThrow(QuestionService::notFound);
    }

    /**
     * Published pages, newest validation first.
     *
     * @param verticalId vertical filter, or {@code null} for the global list
     * @param page       zero-based page
     * @param size       page size
     * @return the page content
     */
    public List<QuestionRequest> listPublished(String verticalId, int page, int size) {
        ensureEnabled();
        return repository.findByStatus(QuestionStatus.PUBLISHED, verticalId, page, size);
    }

    /**
     * @param verticalId vertical filter, or {@code null}
     * @return number of published pages
     */
    public long countPublished(String verticalId) {
        ensureEnabled();
        return repository.countByStatus(QuestionStatus.PUBLISHED, verticalId);
    }

    // ------------------------------------------------------------------ editor

    /**
     * @param page zero-based page
     * @param size page size
     * @return requests awaiting review, most recently changed first
     */
    public List<QuestionRequest> listAwaitingReview(int page, int size) {
        return listByStatus(QuestionStatus.AWAITING_REVIEW, page, size);
    }

    /**
     * @param status status to filter on
     * @param page   zero-based page
     * @param size   page size
     * @return requests in that status, most recently changed first
     */
    public List<QuestionRequest> listByStatus(QuestionStatus status, int page, int size) {
        ensureEnabled();
        return repository.findByStatus(status, null, page, size);
    }

    /**
     * @param status status to filter on
     * @return number of requests in that status
     */
    public long countByStatus(QuestionStatus status) {
        ensureEnabled();
        return repository.countByStatus(status, null);
    }

    /**
     * @return number of requests awaiting review
     */
    public long countAwaitingReview() {
        ensureEnabled();
        return repository.countByStatus(QuestionStatus.AWAITING_REVIEW, null);
    }

    /**
     * @param id request id
     * @return the request, 404 when unknown
     */
    public QuestionRequest detail(String id) {
        ensureEnabled();
        return repository.findById(id).orElseThrow(QuestionService::notFound);
    }

    /**
     * Approves an article: the page becomes public, the visitor is notified once and the address is deleted.
     *
     * @param id  request id
     * @param now current time, epoch milliseconds
     * @return the published request
     * @throws QuestionApiException 404, 409 when not awaiting review, without article or slug, or slug already taken
     */
    public QuestionRequest approve(String id, long now) {
        QuestionRequest request = detail(id);
        requireTransition(request, QuestionStatus.PUBLISHED);
        if (isBlank(request.getArticleJson()) || isBlank(request.getSlug())) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "The request has no article or slug");
        }
        Optional<QuestionRequest> clash = repository.findPublished(request.getVerticalId(), request.getSlug());
        if (clash.isPresent() && !clash.get().getId().equals(request.getId())) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "Slug already published in this vertical");
        }
        request.setPublishedAt(now);
        request.setRejectionReason(null);
        clearLease(request);
        String email = request.getEmail();
        request.setEmail(null);
        QuestionRequest saved = transition(request, QuestionStatus.PUBLISHED, now);
        notifyPublished(email, saved);
        return saved;
    }

    /**
     * Refuses a request: the visitor is notified once and the address is deleted.
     *
     * @param id     request id
     * @param reason editor reason
     * @param now    current time, epoch milliseconds
     * @return the rejected request
     * @throws QuestionApiException 404, 409 when the status does not allow it
     */
    public QuestionRequest reject(String id, String reason, long now) {
        QuestionRequest request = detail(id);
        requireTransition(request, QuestionStatus.REJECTED);
        request.setRejectionReason(reason);
        clearLease(request);
        String email = request.getEmail();
        request.setEmail(null);
        QuestionRequest saved = transition(request, QuestionStatus.REJECTED, now);
        if (email != null) {
            mailService.sendRejected(email, reason, QUESTIONS_EDITION);
        }
        return saved;
    }

    /**
     * Sends the request back to the article run with an editor note. Works on a request awaiting review and on a
     * published one: the page is withdrawn until the new article is approved.
     *
     * @param id   request id
     * @param note editor note
     * @param now  current time, epoch milliseconds
     * @return the request, back to {@code grill_answered}
     * @throws QuestionApiException 404, 409 when the status does not allow it
     */
    public QuestionRequest regenerate(String id, String note, long now) {
        QuestionRequest request = detail(id);
        requireTransition(request, QuestionStatus.GRILL_ANSWERED);
        request.setRegenerationNote(note);
        request.setRunId(null);
        clearLease(request);
        LOGGER.info("Question {} sent back for regeneration", id);
        return transition(request, QuestionStatus.GRILL_ANSWERED, now);
    }

    /**
     * Puts a failed request back in the queue: the attempts counter and the failure reason are cleared. A request
     * that failed before its grill was answered restarts at {@code submitted}, otherwise at {@code grill_answered}.
     *
     * @param id  request id
     * @param now current time, epoch milliseconds
     * @return the queued request
     * @throws QuestionApiException 404, 409 when the request has not failed
     */
    public QuestionRequest retry(String id, long now) {
        QuestionRequest request = detail(id);
        if (request.getStatus() != QuestionStatus.FAILED) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "Only a failed request can be retried");
        }
        QuestionStatus target = request.getGrillAnswers() == null ? QuestionStatus.SUBMITTED
                : QuestionStatus.GRILL_ANSWERED;
        request.setRunId(null);
        request.setRunAttempt(0);
        request.setFailureReason(null);
        request.setQueuedReason(null);
        clearLease(request);
        LOGGER.info("Question {} put back in the queue", id);
        return transition(request, target, now);
    }

    // ------------------------------------------------------------------ helpers

    private void notifyPublished(String email, QuestionRequest published) {
        if (email != null) {
            String base = properties.getPublicBaseUrl().replaceAll("/+$", "");
            mailService.sendPublished(email, base + "/" + published.getVerticalId() + "/questions/" + published.getSlug(),
                    QUESTIONS_EDITION);
        }
    }

    private void requireTransition(QuestionRequest request, QuestionStatus target) {
        if (!request.getStatus().canMoveTo(target)) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "Not allowed from the current status");
        }
    }

    private QuestionRequest transition(QuestionRequest request, QuestionStatus target, long now) {
        requireTransition(request, target);
        request.setStatus(target);
        request.setUpdatedAt(now);
        try {
            return repository.save(request);
        } catch (OptimisticLockingFailureException e) {
            throw new QuestionApiException(HttpStatus.CONFLICT, "The request was changed concurrently, retry");
        }
    }

    private static void clearLease(QuestionRequest request) {
        request.setLeaseOwner(null);
        request.setLeaseExpiresAt(null);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static QuestionApiException notFound() {
        return new QuestionApiException(HttpStatus.NOT_FOUND, "Not found");
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashIp(String ip) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((properties.getIpSalt() + "|" + ip).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
