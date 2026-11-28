package org.open4goods.model.question;

import java.util.List;

/**
 * Visitor answer to one {@link GrillQuestion}.
 *
 * @param questionId id of the answered {@link GrillQuestion}
 * @param choices    selected options, each one of the proposed options
 */
public record GrillAnswer(String questionId, List<String> choices) {
}
