package org.open4goods.nudgerfrontapi.controller.api;

import java.util.List;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.question.GrillAnswersRequestDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionPageDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSubmitRequestDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSubmitResponseDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSummaryDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionTrackingDto;
import org.open4goods.nudgerfrontapi.service.exception.QuestionApiException;
import org.open4goods.nudgerfrontapi.service.question.QuestionMapper;
import org.open4goods.nudgerfrontapi.service.question.QuestionService;
import org.open4goods.nudgerfrontapi.service.question.RateLimitService;
import org.open4goods.nudgerfrontapi.utils.IpUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Public endpoints of the visitor questions feature (ADR 0023). Every endpoint answers 404 while
 * {@code front.questions.enabled} is {@code false}. The text typed by a visitor and the tracking token are never
 * logged. Costly endpoints (submission, similar search, tracking, grill answers) are rate limited per IP.
 */
@RestController
@RequestMapping("/questions")
@Validated
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Questions", description = "Visitor buying questions answered by an agent, validated by an editor")
public class QuestionsController {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionsController.class);


    private final QuestionService questionService;
    private final QuestionMapper mapper;
    private final RateLimitService rateLimitService;

    public QuestionsController(QuestionService questionService, QuestionMapper mapper, RateLimitService rateLimitService) {
        this.questionService = questionService;
        this.mapper = mapper;
        this.rateLimitService = rateLimitService;
    }

    @PostMapping
    @Operation(operationId = "submitQuestion", summary = "Submit a question",
            description = "Verifies the hCaptcha token first, then registers the question. At most 3 questions per IP and per day.",
            parameters = @Parameter(name = "edition", in = ParameterIn.QUERY,
                                 description = "Edition of the site: market and language. Without it, fr-FR.",
                                 schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG)),
            responses = {
                    @ApiResponse(responseCode = "201", description = "Question registered"),
                    @ApiResponse(responseCode = "400", description = "Missing or invalid captcha, unknown vertical, invalid text"),
                    @ApiResponse(responseCode = "404", description = "Feature disabled"),
                    @ApiResponse(responseCode = "429", description = "Rate or daily limit exceeded")
            })
    public ResponseEntity<QuestionSubmitResponseDto> submit(@Valid @RequestBody QuestionSubmitRequestDto request,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition, HttpServletRequest httpRequest) {
        questionService.ensureEnabled();
        String ip = IpUtils.getIp(httpRequest);
        throttle("submit", ip);
        String token = questionService.submit(request, ip, System.currentTimeMillis());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(new QuestionSubmitResponseDto(token));
    }

    @GetMapping("/suivi/{token}")
    @Operation(operationId = "trackQuestion", summary = "Follow a question",
            description = "Status of a request, and the grill to answer when it is ready. The token is the only credential.",
            parameters = {
                    @Parameter(name = "token", in = ParameterIn.PATH, required = true, description = "Tracking token",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Request status"),
                    @ApiResponse(responseCode = "404", description = "Unknown token or feature disabled"),
                    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
            })
    public ResponseEntity<QuestionTrackingDto> track(@PathVariable("token") String token,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition, HttpServletRequest httpRequest) {
        questionService.ensureEnabled();
        throttle("suivi", IpUtils.getIp(httpRequest));
        QuestionRequest request = questionService.track(token);
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(mapper.toTracking(request));
    }

    @PostMapping("/suivi/{token}/grill")
    @Operation(operationId = "answerQuestionGrill", summary = "Answer the grill",
            description = "Every grill question must be answered with proposed options. Only while the status is grill_ready.",
            parameters = {
                    @Parameter(name = "token", in = ParameterIn.PATH, required = true, description = "Tracking token",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Answers stored"),
                    @ApiResponse(responseCode = "400", description = "Invalid answers"),
                    @ApiResponse(responseCode = "404", description = "Unknown token or feature disabled"),
                    @ApiResponse(responseCode = "409", description = "The grill is not awaiting answers"),
                    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
            })
    public ResponseEntity<QuestionTrackingDto> answerGrill(@PathVariable("token") String token,
            @Valid @RequestBody GrillAnswersRequestDto request,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition, HttpServletRequest httpRequest) {
        questionService.ensureEnabled();
        throttle("grill", IpUtils.getIp(httpRequest));
        QuestionRequest updated = questionService.answerGrill(token, request.answers(), System.currentTimeMillis());
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(mapper.toTracking(updated));
    }

    @GetMapping("/similar")
    @Operation(operationId = "similarQuestions", summary = "Similar published questions",
            description = "Published questions close to a text, to suggest before a submission.",
            parameters = {
                    @Parameter(name = "q", in = ParameterIn.QUERY, required = true, description = "Free text",
                            schema = @Schema(type = "string", maxLength = 500)),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Suggestions, possibly empty"),
                    @ApiResponse(responseCode = "404", description = "Feature disabled"),
                    @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
            })
    public ResponseEntity<List<QuestionSummaryDto>> similar(@RequestParam("q") @Size(max = 500) String q,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition, HttpServletRequest httpRequest) {
        questionService.ensureEnabled();
        throttle("similar", IpUtils.getIp(httpRequest));
        List<QuestionSummaryDto> body = questionService.similar(q).stream().map(mapper::toSummary).toList();
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(body);
    }

    @GetMapping("/pages")
    @Operation(operationId = "listQuestionPages", summary = "List published questions",
            description = "Published pages, newest first. Without vertical: the global list.",
            parameters = {
                    @Parameter(name = "vertical", in = ParameterIn.QUERY, description = "Vertical filter",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "page", in = ParameterIn.QUERY, description = "Zero-based page",
                            schema = @Schema(type = "integer", minimum = "0", defaultValue = "0")),
                    @Parameter(name = "size", in = ParameterIn.QUERY, description = "Page size",
                            schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Page of published questions"),
                    @ApiResponse(responseCode = "404", description = "Feature disabled")
            })
    public ResponseEntity<PageDto<QuestionSummaryDto>> list(@RequestParam(name = "vertical", required = false) String vertical,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        List<QuestionSummaryDto> data = questionService.listPublished(vertical, page, size).stream()
                .map(mapper::toSummary).toList();
        long total = questionService.countPublished(vertical);
        PageMetaDto meta = new PageMetaDto(page, size, total, (total + size - 1) / size);
        return ResponseEntity.ok().cacheControl(CacheControlConstants.FIVE_MINUTES_PUBLIC_CACHE).body(new PageDto<>(meta, data));
    }

    @GetMapping("/pages/{vertical}/{slug}")
    @Operation(operationId = "getQuestionPage", summary = "Read a published question page",
            parameters = {
                    @Parameter(name = "vertical", in = ParameterIn.PATH, required = true, description = "Vertical",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "slug", in = ParameterIn.PATH, required = true, description = "Page slug",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Published page"),
                    @ApiResponse(responseCode = "404", description = "No such published page, or feature disabled")
            })
    public ResponseEntity<QuestionPageDto> page(@PathVariable("vertical") String vertical,
            @PathVariable("slug") String slug, @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        QuestionRequest request = questionService.published(vertical, slug);
        return ResponseEntity.ok().cacheControl(CacheControlConstants.FIVE_MINUTES_PUBLIC_CACHE).body(mapper.toPage(request));
    }

    private void throttle(String scope, String ip) {
        if (!rateLimitService.tryAcquire(scope, ip, System.currentTimeMillis())) {
            LOGGER.warn("Questions rate limit exceeded on {}", scope);
            throw new QuestionApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many requests");
        }
    }
}
