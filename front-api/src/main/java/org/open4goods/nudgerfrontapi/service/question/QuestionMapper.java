package org.open4goods.nudgerfrontapi.service.question;

import java.util.List;

import org.open4goods.model.question.GrillQuestion;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.nudgerfrontapi.dto.question.GrillAnswerDto;
import org.open4goods.nudgerfrontapi.dto.question.GrillQuestionDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionEditorDetailDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionEditorSummaryDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionPageDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionSummaryDto;
import org.open4goods.nudgerfrontapi.dto.question.QuestionTrackingDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps {@link QuestionRequest} documents to the public and editor DTOs. The public DTOs never carry the private
 * question, the email, the tracking token, the IP hash, the run or the lease.
 */
@Component
public class QuestionMapper {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionMapper.class);

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    /** @param r request @return visitor tracking view */
    public QuestionTrackingDto toTracking(QuestionRequest r) {
        boolean published = r.getStatus().name().equals("PUBLISHED");
        return new QuestionTrackingDto(r.getStatus().value(), r.getReformulation(),
                r.getStatus().name().equals("GRILL_READY") ? toGrill(r.getGrill()) : null,
                published ? r.getVerticalId() : null, published ? r.getSlug() : null,
                r.getStatus().name().equals("REJECTED") ? r.getRejectionReason() : null,
                r.getQueuedReason() != null && !r.getQueuedReason().isBlank());
    }

    /** @param r published request @return public card */
    public QuestionSummaryDto toSummary(QuestionRequest r) {
        return new QuestionSummaryDto(r.getVerticalId(), r.getSlug(), r.getReformulation(), r.getArticleTitle(),
                value(r.getPublishedAt()));
    }

    /** @param r published request @return public page */
    public QuestionPageDto toPage(QuestionRequest r) {
        return new QuestionPageDto(r.getVerticalId(), r.getSlug(), r.getReformulation(), parse(r.getArticleJson()),
                value(r.getPublishedAt()));
    }

    /** @param r request @return editor list row */
    public QuestionEditorSummaryDto toEditorSummary(QuestionRequest r) {
        return new QuestionEditorSummaryDto(r.getId(), r.getVerticalId(), r.getReformulation(), r.getArticleTitle(),
                r.getSlug(), r.getStatus().value(), value(r.getUpdatedAt()), r.getFailureReason(), r.getRunAttempt());
    }

    /** @param r request @return editor detail */
    public QuestionEditorDetailDto toEditorDetail(QuestionRequest r) {
        List<GrillAnswerDto> answers = r.getGrillAnswers() == null ? null
                : r.getGrillAnswers().stream().map(a -> new GrillAnswerDto(a.questionId(), a.choices())).toList();
        return new QuestionEditorDetailDto(r.getId(), r.getVerticalId(), r.getQuestion(), r.getReformulation(),
                toGrill(r.getGrill()), answers, parse(r.getArticleJson()), r.getSlug(), r.getStatus().value(),
                r.getRegenerationNote(), r.getRejectionReason(), value(r.getCreatedAt()), value(r.getUpdatedAt()), r.getFailureReason(), r.getRunAttempt(),
                r.getQueuedReason());
    }

    private static List<GrillQuestionDto> toGrill(List<GrillQuestion> grill) {
        return grill == null ? null
                : grill.stream().map(q -> new GrillQuestionDto(q.id(), q.text(), q.options(), q.multiple())).toList();
    }

    private JsonNode parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            LOGGER.error("Stored article is not valid JSON: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private static long value(Long v) {
        return v == null ? 0L : v;
    }
}
