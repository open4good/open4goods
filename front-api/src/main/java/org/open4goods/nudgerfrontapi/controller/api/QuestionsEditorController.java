package org.open4goods.nudgerfrontapi.controller.api;

import java.util.List;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.question.QuestionStatus;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionEditorDetailDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionEditorSummaryDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionRegenerateRequestDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionRejectRequestDto;
import org.open4goods.nudgerfrontapi.service.exception.QuestionApiException;
import org.open4goods.nudgerfrontapi.service.question.QuestionMapper;
import org.open4goods.nudgerfrontapi.service.question.QuestionService;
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
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Editor endpoints of the visitor questions feature (ADR 0023), reserved to {@code ROLE_SITEEDITOR}: list of the
 * articles to validate, detail, approve, reject with a reason, regenerate with a note. Answers 404 while
 * {@code front.questions.enabled} is {@code false}.
 */
@RestController
@RequestMapping("/questions/editor")
@Validated
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Questions editor", description = "Validation of visitor question pages by an editor")
public class QuestionsEditorController {


    private final QuestionService questionService;
    private final QuestionMapper mapper;

    public QuestionsEditorController(QuestionService questionService, QuestionMapper mapper) {
        this.questionService = questionService;
        this.mapper = mapper;
    }

    @GetMapping
    @Operation(operationId = "listPendingQuestions", summary = "Questions awaiting review",
            parameters = {
                    @Parameter(name = "page", in = ParameterIn.QUERY, description = "Zero-based page",
                            schema = @Schema(type = "integer", minimum = "0", defaultValue = "0")),
                    @Parameter(name = "size", in = ParameterIn.QUERY, description = "Page size",
                            schema = @Schema(type = "integer", minimum = "1", maximum = "100", defaultValue = "20")),
                    @Parameter(name = "status", in = ParameterIn.QUERY,
                            description = "Workflow status to list, awaiting_review by default",
                            schema = @Schema(type = "string", defaultValue = "awaiting_review",
                                    allowableValues = {"awaiting_review", "failed", "submitted", "grill_ready",
                                            "grill_answered", "generating", "published", "rejected", "expired"})),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Requests in the status"),
                    @ApiResponse(responseCode = "400", description = "Unknown status"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Feature disabled")
            })
    public ResponseEntity<PageDto<QuestionEditorSummaryDto>> pending(
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(name = "status", defaultValue = "awaiting_review") String status,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        QuestionStatus filter;
        try {
            filter = QuestionStatus.fromValue(status);
        } catch (IllegalArgumentException e) {
            throw new QuestionApiException(HttpStatus.BAD_REQUEST, "Unknown status");
        }
        List<QuestionEditorSummaryDto> data = questionService.listByStatus(filter, page, size).stream()
                .map(mapper::toEditorSummary).toList();
        long total = questionService.countByStatus(filter);
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE)
                .body(new PageDto<>(new PageMetaDto(page, size, total, (total + size - 1) / size), data));
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getQuestionForReview", summary = "Question detail", description = "Includes the private question text and the article JSON.",
            parameters = {
                    @Parameter(name = "id", in = ParameterIn.PATH, required = true, description = "Request id",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Request detail"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Unknown request or feature disabled")
            })
    public ResponseEntity<QuestionEditorDetailDto> detail(@PathVariable("id") String id,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(mapper.toEditorDetail(questionService.detail(id)));
    }

    @PostMapping("/{id}/approve")
    @Operation(operationId = "approveQuestion", summary = "Approve and publish",
            description = "Publishes the page, notifies the visitor once by email when an address was given, then deletes it.",
            parameters = {
                    @Parameter(name = "id", in = ParameterIn.PATH, required = true, description = "Request id",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Page published"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Unknown request or feature disabled"),
                    @ApiResponse(responseCode = "409", description = "Not awaiting review, or slug already taken")
            })
    public ResponseEntity<QuestionEditorDetailDto> approve(@PathVariable("id") String id,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ok(mapper.toEditorDetail(questionService.approve(id, System.currentTimeMillis())));
    }

    @PostMapping("/{id}/reject")
    @Operation(operationId = "rejectQuestion", summary = "Reject with a reason",
            description = "Refuses the request, notifies the visitor once by email when an address was given, then deletes it.",
            parameters = {
                    @Parameter(name = "id", in = ParameterIn.PATH, required = true, description = "Request id",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Request rejected"),
                    @ApiResponse(responseCode = "400", description = "Missing reason"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Unknown request or feature disabled"),
                    @ApiResponse(responseCode = "409", description = "Not awaiting review")
            })
    public ResponseEntity<QuestionEditorDetailDto> reject(@PathVariable("id") String id,
            @Valid @RequestBody QuestionRejectRequestDto body,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ok(mapper.toEditorDetail(questionService.reject(id, body.motif(), System.currentTimeMillis())));
    }

    @PostMapping("/{id}/regenerate")
    @Operation(operationId = "regenerateQuestion", summary = "Regenerate with a note",
            description = "Sends the request back to the article run. Works on a page awaiting review and on a published page, "
                    + "which is withdrawn until the new article is approved.",
            parameters = {
                    @Parameter(name = "id", in = ParameterIn.PATH, required = true, description = "Request id",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Request queued for a new article run"),
                    @ApiResponse(responseCode = "400", description = "Missing note"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Unknown request or feature disabled"),
                    @ApiResponse(responseCode = "409", description = "Status does not allow regeneration")
            })
    public ResponseEntity<QuestionEditorDetailDto> regenerate(@PathVariable("id") String id,
            @Valid @RequestBody QuestionRegenerateRequestDto body,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ok(mapper.toEditorDetail(questionService.regenerate(id, body.note(), System.currentTimeMillis())));
    }

    @PostMapping("/{id}/retry")
    @Operation(operationId = "retryQuestion", summary = "Put a failed request back in the queue",
            description = "Clears the failure reason and the attempts counter, then queues the request again.",
            parameters = {
                    @Parameter(name = "id", in = ParameterIn.PATH, required = true, description = "Request id",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Request queued again"),
                    @ApiResponse(responseCode = "403", description = "Not an editor"),
                    @ApiResponse(responseCode = "404", description = "Unknown request or feature disabled"),
                    @ApiResponse(responseCode = "409", description = "The request has not failed")
            })
    public ResponseEntity<QuestionEditorDetailDto> retry(@PathVariable("id") String id,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ok(mapper.toEditorDetail(questionService.retry(id, System.currentTimeMillis())));
    }

    private static ResponseEntity<QuestionEditorDetailDto> ok(QuestionEditorDetailDto body) {
        return ResponseEntity.ok().cacheControl(CacheControlConstants.PRIVATE_NO_STORE_CACHE).body(body);
    }
}
