package org.open4goods.model.question;

import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.core.query.SeqNoPrimaryTerm;

/**
 * State of one visitor question and of the article answering it (ADR 0023), stored in the Elasticsearch index
 * {@value #INDEX_NAME}. Shared by front-api (public and editor endpoints) and api (orchestration).
 *
 * <p>Privacy: {@link #getQuestion()}, {@link #getEmail()} and {@link #getTrackingToken()} must never be logged
 * nor published; only {@link #getReformulation()} and the article are public. The IP is stored hashed.
 *
 * <p>Concurrent writers (front-api, api) rely on the optimistic locking version {@link #getSeqNoPrimaryTerm()}.
 */
@Document(indexName = QuestionRequest.INDEX_NAME, createIndex = true)
public class QuestionRequest {

	/** Name of the Elasticsearch index. */
	public static final String INDEX_NAME = "questions";

	/** Document id (UUID). */
	@Id @Field(type = FieldType.Keyword)
	private String id;

	/** Optimistic locking version; never serialised in the document. */
	private SeqNoPrimaryTerm seqNoPrimaryTerm;

	/** Random tracking token, 256 bits, url-safe base64 (visitor secret). */
	@Field(type = FieldType.Keyword)
	private String trackingToken;

	/** Vertical the question is about. */
	@Field(type = FieldType.Keyword)
	private String verticalId;

	/** Text typed by the visitor. Private: never published, never logged. */
	@Field(type = FieldType.Text, analyzer = "french")
	private String question;

	/** Reformulation without identifying detail, the only public form of the question. */
	@Field(type = FieldType.Text, analyzer = "french")
	private String reformulation;

	/** Grill questions asked to the visitor (set by the grill run). */
	@Field(type = FieldType.Object, enabled = false)
	private List<GrillQuestion> grill;

	/** Visitor answers to the grill. */
	@Field(type = FieldType.Object, enabled = false)
	private List<GrillAnswer> grillAnswers;

	/** Article as JSON text, validated by api against the article schema. */
	@Field(type = FieldType.Text, index = false)
	private String articleJson;

	/** Article title, copied from the article for the similarity search and the lists. */
	@Field(type = FieldType.Text, analyzer = "french")
	private String articleTitle;

	/** Page slug, unique per vertical among published pages. */
	@Field(type = FieldType.Keyword)
	private String slug;

	/** Workflow status. */
	@Field(type = FieldType.Keyword)
	private QuestionStatus status;

	/** Id of the agent runner run in progress, to resume polling after a restart. */
	@Field(type = FieldType.Keyword)
	private String runId;

	/** Attempt number of the current run (1, then 2 after a validation failure). */
	@Field(type = FieldType.Integer)
	private Integer runAttempt;

	/** Why the request failed or was refused by the grill run; no visitor text. */
	@Field(type = FieldType.Text, index = false)
	private String failureReason;

	/** Why the request waits in the queue ({@code daily_cap}, {@code budget}); {@code null} when it does not. */
	@Field(type = FieldType.Keyword)
	private String queuedReason;

	/** api instance owning the lease. */
	@Field(type = FieldType.Keyword)
	private String leaseOwner;

	/** Lease expiry, epoch milliseconds. */
	@Field(type = FieldType.Long)
	private Long leaseExpiresAt;

	/**
	 * Optional notification address; deleted when an editor publishes or refuses the question (the visitor is notified),
	 * and without any send when the question expires or is out of scope. A failed question keeps it.
	 */
	@Field(type = FieldType.Keyword, index = false)
	private String email;

	/** Salted SHA-256 of the submitter IP, for the daily quota only. */
	@Field(type = FieldType.Keyword)
	private String ipHash;

	/** Reason of the refusal, set by the editor. */
	@Field(type = FieldType.Text, index = false)
	private String rejectionReason;

	/** Editor note handed to the next article run. */
	@Field(type = FieldType.Text, index = false)
	private String regenerationNote;

	/** Creation instant, epoch milliseconds. */
	@Field(type = FieldType.Long)
	private Long createdAt;

	/** Last change instant, epoch milliseconds. */
	@Field(type = FieldType.Long)
	private Long updatedAt;

	/** Instant the visitor answered the grill, epoch milliseconds. */
	@Field(type = FieldType.Long)
	private Long grillAnsweredAt;

	/** Instant of the editor approval, epoch milliseconds. */
	@Field(type = FieldType.Long)
	private Long publishedAt;

	/** @return document id (UUID). */
	public String getId() {
		return id;
	}

	/** @param id document id (UUID). */
	public void setId(String id) {
		this.id = id;
	}

	/** @return optimistic locking version; never serialised in the document. */
	public SeqNoPrimaryTerm getSeqNoPrimaryTerm() {
		return seqNoPrimaryTerm;
	}

	/** @param seqNoPrimaryTerm optimistic locking version; never serialised in the document. */
	public void setSeqNoPrimaryTerm(SeqNoPrimaryTerm seqNoPrimaryTerm) {
		this.seqNoPrimaryTerm = seqNoPrimaryTerm;
	}

	/** @return random tracking token, 256 bits, url-safe base64 (visitor secret). */
	public String getTrackingToken() {
		return trackingToken;
	}

	/** @param trackingToken random tracking token, 256 bits, url-safe base64 (visitor secret). */
	public void setTrackingToken(String trackingToken) {
		this.trackingToken = trackingToken;
	}

	/** @return vertical the question is about. */
	public String getVerticalId() {
		return verticalId;
	}

	/** @param verticalId vertical the question is about. */
	public void setVerticalId(String verticalId) {
		this.verticalId = verticalId;
	}

	/** @return text typed by the visitor. Private: never published, never logged. */
	public String getQuestion() {
		return question;
	}

	/** @param question text typed by the visitor. Private: never published, never logged. */
	public void setQuestion(String question) {
		this.question = question;
	}

	/** @return reformulation without identifying detail, the only public form of the question. */
	public String getReformulation() {
		return reformulation;
	}

	/** @param reformulation reformulation without identifying detail, the only public form of the question. */
	public void setReformulation(String reformulation) {
		this.reformulation = reformulation;
	}

	/** @return grill questions asked to the visitor (set by the grill run). */
	public List<GrillQuestion> getGrill() {
		return grill;
	}

	/** @param grill grill questions asked to the visitor (set by the grill run). */
	public void setGrill(List<GrillQuestion> grill) {
		this.grill = grill;
	}

	/** @return visitor answers to the grill. */
	public List<GrillAnswer> getGrillAnswers() {
		return grillAnswers;
	}

	/** @param grillAnswers visitor answers to the grill. */
	public void setGrillAnswers(List<GrillAnswer> grillAnswers) {
		this.grillAnswers = grillAnswers;
	}

	/** @return article as JSON text, validated by api against the article schema. */
	public String getArticleJson() {
		return articleJson;
	}

	/** @param articleJson article as JSON text, validated by api against the article schema. */
	public void setArticleJson(String articleJson) {
		this.articleJson = articleJson;
	}

	/** @return article title, copied from the article for the similarity search and the lists. */
	public String getArticleTitle() {
		return articleTitle;
	}

	/** @param articleTitle article title, copied from the article for the similarity search and the lists. */
	public void setArticleTitle(String articleTitle) {
		this.articleTitle = articleTitle;
	}

	/** @return page slug, unique per vertical among published pages. */
	public String getSlug() {
		return slug;
	}

	/** @param slug page slug, unique per vertical among published pages. */
	public void setSlug(String slug) {
		this.slug = slug;
	}

	/** @return workflow status. */
	public QuestionStatus getStatus() {
		return status;
	}

	/** @param status workflow status. */
	public void setStatus(QuestionStatus status) {
		this.status = status;
	}

	/** @return id of the agent runner run in progress, to resume polling after a restart. */
	public String getRunId() {
		return runId;
	}

	/** @param runId id of the agent runner run in progress, to resume polling after a restart. */
	public void setRunId(String runId) {
		this.runId = runId;
	}

	/** @return attempt number of the current run. */
	public Integer getRunAttempt() {
		return runAttempt;
	}

	/** @param runAttempt attempt number of the current run. */
	public void setRunAttempt(Integer runAttempt) {
		this.runAttempt = runAttempt;
	}

	/** @return why the request failed or was refused by the grill run. */
	public String getFailureReason() {
		return failureReason;
	}

	/** @param failureReason why the request failed or was refused by the grill run. */
	public void setFailureReason(String failureReason) {
		this.failureReason = failureReason;
	}

	/** @return why the request waits in the queue, {@code null} when it does not. */
	public String getQueuedReason() {
		return queuedReason;
	}

	/** @param queuedReason why the request waits in the queue, {@code null} when it does not. */
	public void setQueuedReason(String queuedReason) {
		this.queuedReason = queuedReason;
	}

	/** @return api instance owning the lease. */
	public String getLeaseOwner() {
		return leaseOwner;
	}

	/** @param leaseOwner api instance owning the lease. */
	public void setLeaseOwner(String leaseOwner) {
		this.leaseOwner = leaseOwner;
	}

	/** @return lease expiry, epoch milliseconds. */
	public Long getLeaseExpiresAt() {
		return leaseExpiresAt;
	}

	/** @param leaseExpiresAt lease expiry, epoch milliseconds. */
	public void setLeaseExpiresAt(Long leaseExpiresAt) {
		this.leaseExpiresAt = leaseExpiresAt;
	}

	/** @return optional notification address; see the field for when it is deleted. */
	public String getEmail() {
		return email;
	}

	/** @param email optional notification address; see the field for when it is deleted. */
	public void setEmail(String email) {
		this.email = email;
	}

	/** @return salted SHA-256 of the submitter IP, for the daily quota only. */
	public String getIpHash() {
		return ipHash;
	}

	/** @param ipHash salted SHA-256 of the submitter IP, for the daily quota only. */
	public void setIpHash(String ipHash) {
		this.ipHash = ipHash;
	}

	/** @return reason of the refusal, set by the editor. */
	public String getRejectionReason() {
		return rejectionReason;
	}

	/** @param rejectionReason reason of the refusal, set by the editor. */
	public void setRejectionReason(String rejectionReason) {
		this.rejectionReason = rejectionReason;
	}

	/** @return editor note handed to the next article run. */
	public String getRegenerationNote() {
		return regenerationNote;
	}

	/** @param regenerationNote editor note handed to the next article run. */
	public void setRegenerationNote(String regenerationNote) {
		this.regenerationNote = regenerationNote;
	}

	/** @return creation instant, epoch milliseconds. */
	public Long getCreatedAt() {
		return createdAt;
	}

	/** @param createdAt creation instant, epoch milliseconds. */
	public void setCreatedAt(Long createdAt) {
		this.createdAt = createdAt;
	}

	/** @return last change instant, epoch milliseconds. */
	public Long getUpdatedAt() {
		return updatedAt;
	}

	/** @param updatedAt last change instant, epoch milliseconds. */
	public void setUpdatedAt(Long updatedAt) {
		this.updatedAt = updatedAt;
	}

	/** @return instant the visitor answered the grill, epoch milliseconds. */
	public Long getGrillAnsweredAt() {
		return grillAnsweredAt;
	}

	/** @param grillAnsweredAt instant the visitor answered the grill, epoch milliseconds. */
	public void setGrillAnsweredAt(Long grillAnsweredAt) {
		this.grillAnsweredAt = grillAnsweredAt;
	}

	/** @return instant of the editor approval, epoch milliseconds. */
	public Long getPublishedAt() {
		return publishedAt;
	}

	/** @param publishedAt instant of the editor approval, epoch milliseconds. */
	public void setPublishedAt(Long publishedAt) {
		this.publishedAt = publishedAt;
	}

}
