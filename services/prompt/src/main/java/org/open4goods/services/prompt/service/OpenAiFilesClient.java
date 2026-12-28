package org.open4goods.services.prompt.service;

import java.io.File;
import java.time.Duration;

import org.open4goods.services.prompt.dto.openai.FileUploadResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Client for interacting with the OpenAI Files API.
 */
@Component
public class OpenAiFilesClient {

    private static final Logger logger = LoggerFactory.getLogger(OpenAiFilesClient.class);
    private static final String FILES_URL = "https://api.openai.com/v1/files";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    /** Longest silence of the server, not the length of a transfer: batch files can be large. */
    private static final Duration READ_TIMEOUT = Duration.ofMinutes(5);

    private final RestClient restClient;
    private final Environment environment;
    private final String filesUrl;

    @Autowired
    public OpenAiFilesClient(Environment environment) {
        this(environment, FILES_URL, READ_TIMEOUT);
    }

    OpenAiFilesClient(Environment environment, String filesUrl, Duration readTimeout) {
        this.environment = environment;
        this.filesUrl = filesUrl;
        this.restClient = restClient(CONNECT_TIMEOUT, readTimeout);
    }

    /**
     * Client of the OpenAI APIs. The request factory is set explicitly, otherwise {@link RestClient} picks one from the
     * classpath: this one streams request bodies, and its read timeout applies to each read, not to the whole exchange.
     */
    static RestClient restClient(Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    public FileUploadResponse uploadFile(File file, String purpose) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new FileSystemResource(file));
        body.add("purpose", purpose);
        FileUploadResponse fileResponse = restClient.post()
                .uri(filesUrl)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + resolveApiKey())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(FileUploadResponse.class);
        if (fileResponse == null) {
            throw new IllegalStateException("File upload failed, null response");
        }
        logger.info("Uploaded file {} with id {}", file.getName(), fileResponse.getId());
        return fileResponse;
    }

    /**
     * Downloads the content of a file from the OpenAI Files API.
     *
     * @param fileId the ID of the file to download.
     * @return the content of the file as a String.
     */
    public String downloadFileContent(String fileId) {
        String content = restClient.get()
                .uri(filesUrl + "/" + fileId + "/content")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + resolveApiKey())
                .retrieve()
                .body(String.class);
        if (content == null) {
            throw new IllegalStateException("Failed to download content for file " + fileId);
        }
        logger.info("Downloaded content for file {} successfully.", fileId);
        return content;
    }

    private String resolveApiKey() {
        String apiKey = environment.getProperty("spring.ai.openai.api-key");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("Missing spring.ai.openai.api-key for OpenAI files API");
        }
        return apiKey;
    }
}
