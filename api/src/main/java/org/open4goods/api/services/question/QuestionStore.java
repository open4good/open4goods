package org.open4goods.api.services.question;

import java.util.List;
import java.util.Optional;

import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.open4goods.services.productrepository.question.QuestionRepository;

/**
 * Storage port of the orchestrator over the {@code questions} index. Writes are optimistic: a concurrent change
 * surfaces as an {@link org.springframework.dao.OptimisticLockingFailureException}.
 */
public interface QuestionStore {

    /**
     * @param status status
     * @param limit  maximum requests
     * @return the requests of that status, oldest first
     */
    List<QuestionRequest> oldest(QuestionStatus status, int limit);

    /**
     * @param request request, its version is checked
     * @return the stored request with its new version
     */
    QuestionRequest save(QuestionRequest request);

    /**
     * @param verticalId vertical
     * @param slug       slug
     * @return the published request of that page
     */
    Optional<QuestionRequest> findPublished(String verticalId, String slug);

    /**
     * {@link QuestionStore} over {@link QuestionRepository}.
     *
     * @param repository the shared repository
     * @return the store
     */
    static QuestionStore of(QuestionRepository repository) {
        return new QuestionStore() {
            @Override
            public List<QuestionRequest> oldest(QuestionStatus status, int limit) {
                return repository.findByStatus(status, null, 0, QuestionRepository.MAX_PAGE_SIZE).stream()
                        .sorted(java.util.Comparator.comparing(r -> r.getCreatedAt() == null ? 0L : r.getCreatedAt()))
                        .limit(limit).toList();
            }

            @Override
            public QuestionRequest save(QuestionRequest request) {
                return repository.save(request);
            }

            @Override
            public Optional<QuestionRequest> findPublished(String verticalId, String slug) {
                return repository.findPublished(verticalId, slug);
            }
        };
    }
}
