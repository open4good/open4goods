package org.open4goods.services.productrepository.question;

import java.util.List;
import java.util.Optional;

import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Criteria;
import org.springframework.data.elasticsearch.core.query.CriteriaQuery;
import org.springframework.data.elasticsearch.core.query.Query;

/**
 * Elasticsearch storage of the {@link QuestionRequest}s (index {@value QuestionRequest#INDEX_NAME}, ADR 0023).
 * Used by front-api (visitor and editor endpoints) and api (orchestration). Writes use the optimistic locking
 * version of the document: a concurrent change surfaces as an
 * {@link org.springframework.dao.OptimisticLockingFailureException}.
 */
public class QuestionRepository {

	/** Largest page served. */
	public static final int MAX_PAGE_SIZE = 100;

	private final ElasticsearchOperations operations;

	public QuestionRepository(ElasticsearchOperations operations) {
		this.operations = operations;
	}

	/**
	 * Stores a request (creating the index on first use) and makes it searchable at once.
	 *
	 * @param request the request; its {@code seqNoPrimaryTerm} is checked when set
	 * @return the stored request, with its new version
	 */
	public QuestionRequest save(QuestionRequest request) {
		IndexOperations index = operations.indexOps(QuestionRequest.class);
		if (!index.exists()) {
			index.createWithMapping();
		}
		QuestionRequest saved = operations.save(request);
		index.refresh();
		return saved;
	}

	/**
	 * @param id document id
	 * @return the request, empty when absent or when the index does not exist yet
	 */
	public Optional<QuestionRequest> findById(String id) {
		if (!indexExists()) {
			return Optional.empty();
		}
		return Optional.ofNullable(operations.get(id, QuestionRequest.class));
	}

	/**
	 * @param token visitor tracking token
	 * @return the request, empty when unknown
	 */
	public Optional<QuestionRequest> findByTrackingToken(String token) {
		return first(new Criteria("trackingToken").is(token));
	}

	/**
	 * @param verticalId vertical
	 * @param slug       page slug
	 * @return the published request of that page, empty when none
	 */
	public Optional<QuestionRequest> findPublished(String verticalId, String slug) {
		return first(new Criteria("status").is(QuestionStatus.PUBLISHED.name()).and("verticalId").is(verticalId)
				.and("slug").is(slug));
	}

	/**
	 * Requests of a status, newest first: by validation instant for published pages, by last change otherwise.
	 *
	 * @param status     the status
	 * @param verticalId vertical filter, or {@code null}
	 * @param page       zero-based page
	 * @param size       page size, capped at {@link #MAX_PAGE_SIZE}
	 * @return the page content, empty when the index does not exist yet
	 */
	public List<QuestionRequest> findByStatus(QuestionStatus status, String verticalId, int page, int size) {
		if (!indexExists()) {
			return List.of();
		}
		Criteria criteria = new Criteria("status").is(status.name());
		if (verticalId != null) {
			criteria = criteria.and("verticalId").is(verticalId);
		}
		Query query = new CriteriaQuery(criteria);
		query.setPageable(PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by(Sort.Direction.DESC, status == QuestionStatus.PUBLISHED ? "publishedAt" : "updatedAt")));
		return operations.search(query, QuestionRequest.class).stream().map(SearchHit::getContent).toList();
	}

	/**
	 * Number of requests of a status.
	 *
	 * @param status     the status
	 * @param verticalId vertical filter, or {@code null}
	 * @return the count, 0 when the index does not exist yet
	 */
	public long countByStatus(QuestionStatus status, String verticalId) {
		if (!indexExists()) {
			return 0;
		}
		Criteria criteria = new Criteria("status").is(status.name());
		if (verticalId != null) {
			criteria = criteria.and("verticalId").is(verticalId);
		}
		return operations.count(new CriteriaQuery(criteria), QuestionRequest.class);
	}

	/**
	 * Requests submitted by an IP since an instant, whatever their status: the daily quota.
	 *
	 * @param ipHash  hashed IP
	 * @param sinceMs epoch milliseconds
	 * @return the count, 0 when the index does not exist yet
	 */
	public long countByIpSince(String ipHash, long sinceMs) {
		if (!indexExists()) {
			return 0;
		}
		return operations.count(new CriteriaQuery(new Criteria("ipHash").is(ipHash).and("createdAt").greaterThanEqual(sinceMs)),
				QuestionRequest.class);
	}

	/**
	 * Published pages close to a text, best match first: the duplicate suggestion before a submission. Matches on the
	 * reformulation and the article title only, never on the private question.
	 *
	 * @param text  free text
	 * @param limit maximum results
	 * @return published requests, best first
	 */
	public List<QuestionRequest> findSimilarPublished(String text, int limit) {
		if (!indexExists()) {
			return List.of();
		}
		NativeQuery query = NativeQuery.builder()
				.withQuery(q -> q.bool(b -> b
						.filter(f -> f.term(t -> t.field("status").value(QuestionStatus.PUBLISHED.name())))
						.must(m -> m.multiMatch(mm -> mm.query(text).fields("reformulation", "articleTitle")))))
				.withPageable(PageRequest.of(0, Math.min(limit, MAX_PAGE_SIZE)))
				.build();
		SearchHits<QuestionRequest> hits = operations.search(query, QuestionRequest.class);
		return hits.stream().map(SearchHit::getContent).toList();
	}

	private Optional<QuestionRequest> first(Criteria criteria) {
		if (!indexExists()) {
			return Optional.empty();
		}
		Query query = new CriteriaQuery(criteria);
		query.setPageable(PageRequest.of(0, 1));
		return operations.search(query, QuestionRequest.class).stream().map(SearchHit::getContent).findFirst();
	}

	private boolean indexExists() {
		return operations.indexOps(QuestionRequest.class).exists();
	}
}
