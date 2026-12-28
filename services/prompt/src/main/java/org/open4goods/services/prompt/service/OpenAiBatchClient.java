package org.open4goods.services.prompt.service;

import java.io.File;
import java.time.Duration;

import org.open4goods.services.prompt.dto.openai.BatchCreateRequest;
import org.open4goods.services.prompt.dto.openai.BatchJobResponse;
import org.open4goods.services.prompt.dto.openai.FileUploadResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client for interacting with the OpenAI Batch API.
 * <p>
 * This client handles file uploads and batch job creation as well as status checking and result retrieval.
 * </p>
 */
@Component
public class OpenAiBatchClient {

    private static final Logger logger = LoggerFactory.getLogger(OpenAiBatchClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration READ_TIMEOUT = Duration.ofMinutes(2);

    private final RestClient restClient;
    private final OpenAiFilesClient filesClient;
    private final Environment environment;

    @Autowired
    public OpenAiBatchClient(OpenAiFilesClient filesClient, Environment environment) {
        this(filesClient, environment, READ_TIMEOUT);
    }

    OpenAiBatchClient(OpenAiFilesClient filesClient, Environment environment, Duration readTimeout) {
        this.filesClient = filesClient;
        this.environment = environment;
        this.restClient = OpenAiFilesClient.restClient(CONNECT_TIMEOUT, readTimeout);
    }

    public BatchJobResponse submitBatch(File submissionFile) {
        // (Existing implementation remains unchanged)
        FileUploadResponse uploadResponse = filesClient.uploadFile(submissionFile, "batch");
        String fileId = uploadResponse.getId();
        BatchCreateRequest requestPayload = new BatchCreateRequest(fileId, "/v1/chat/completions", "24h", null);
        BatchJobResponse batchJobResponse = restClient.post()
                .uri(resolveBatchEndpoint())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + resolveApiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(requestPayload)
                .retrieve()
                .body(BatchJobResponse.class);
        if (batchJobResponse == null) {
            throw new IllegalStateException("Batch job submission failed, null response");
        }
        logger.info("Submitted batch job to OpenAI: {}", batchJobResponse.id());
        return batchJobResponse;
    }

    /**
     * Retrieves the status of a batch job from the Batch API.
     *
     * @param jobId the internal job ID.
     * @return the BatchJobResponse representing the current status.
     */
    public BatchJobResponse getBatchStatus(String jobId) {
        BatchJobResponse statusResponse = restClient.get()
                .uri(resolveBatchEndpoint() + "/" + jobId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + resolveApiKey())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(BatchJobResponse.class);
        if (statusResponse == null) {
            throw new IllegalStateException("Failed to retrieve batch status for job " + jobId);
        }
        logger.info("Retrieved batch status for job {}: {}", jobId, statusResponse.status());
        return statusResponse;
    }

    /**
     * Downloads the output of a completed batch job.
     *
     * @param jobId the internal job ID.
     * @return the output file content as a String.
     */
    public String downloadBatchOutput(String jobId) {
        // Get the batch status to retrieve the output file ID.
        BatchJobResponse statusResponse = getBatchStatus(jobId);
        String outputFileId = statusResponse.outputFileId();
        if (outputFileId == null || outputFileId.isEmpty()) {
            throw new IllegalStateException("Output file ID is not available for job " + jobId);
        }
        // Use the files client to download the file content.
        return filesClient.downloadFileContent(outputFileId);
    	
    }

    private String resolveBatchEndpoint() {
        String endpoint = environment.getProperty("spring.ai.openai.batch.endpoint");
        if (endpoint != null && !endpoint.isBlank()) {
            return endpoint;
        }
        endpoint = environment.getProperty("gen-ai-config.batch-api-endpoint");
        if (endpoint != null && !endpoint.isBlank()) {
            return endpoint;
        }
        return "https://api.openai.com/v1/batches";
    }

    private String resolveApiKey() {
        String apiKey = environment.getProperty("spring.ai.openai.api-key");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Missing spring.ai.openai.api-key for OpenAI batch");
        }
        return apiKey;
    }
}
