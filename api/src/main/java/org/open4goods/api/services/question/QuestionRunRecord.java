package org.open4goods.api.services.question;

import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

/**
 * One booked agent run, stored in the index {@value #INDEX_NAME}. Holds no visitor text.
 */
@Document(indexName = QuestionRunRecord.INDEX_NAME, createIndex = true)
public class QuestionRunRecord {

    /** Index name. */
    public static final String INDEX_NAME = "question-runs";

    @Id
    @Field(type = FieldType.Keyword)
    private String runId;

    @Field(type = FieldType.Keyword)
    private String runType;

    @Field(type = FieldType.Keyword)
    private String requestId;

    @Field(type = FieldType.Integer)
    private Integer runAttempt;

    @Field(type = FieldType.Double)
    private Double costUsd;

    @Field(type = FieldType.Long)
    private Long bookedAt;

    /** @return runner run id */
    public String getRunId() { return runId; }
    /** @param runId runner run id */
    public void setRunId(String runId) { this.runId = runId; }
    /** @return run type */
    public String getRunType() { return runType; }
    /** @param runType run type */
    public void setRunType(String runType) { this.runType = runType; }
    /** @return request id */
    public String getRequestId() { return requestId; }
    /** @param requestId request id */
    public void setRequestId(String requestId) { this.requestId = requestId; }
    /** @return attempt number of the request */
    public Integer getRunAttempt() { return runAttempt; }
    /** @param runAttempt attempt number of the request */
    public void setRunAttempt(Integer runAttempt) { this.runAttempt = runAttempt; }
    /** @return cost in USD */
    public Double getCostUsd() { return costUsd; }
    /** @param costUsd cost in USD */
    public void setCostUsd(Double costUsd) { this.costUsd = costUsd; }
    /** @return booking instant, epoch milliseconds */
    public Long getBookedAt() { return bookedAt; }
    /** @param bookedAt booking instant, epoch milliseconds */
    public void setBookedAt(Long bookedAt) { this.bookedAt = bookedAt; }
}
