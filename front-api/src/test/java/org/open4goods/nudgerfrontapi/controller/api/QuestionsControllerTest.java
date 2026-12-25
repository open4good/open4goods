package org.open4goods.nudgerfrontapi.controller.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.question.QuestionRequest;
import org.open4goods.model.question.QuestionStatus;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.EditionConversion;
import org.open4goods.nudgerfrontapi.controller.advice.QuestionsExceptionHandler;
import org.open4goods.nudgerfrontapi.config.properties.QuestionsProperties;
import org.open4goods.nudgerfrontapi.config.properties.RateLimitProperties;
import org.open4goods.nudgerfrontapi.service.question.QuestionMailService;
import org.open4goods.nudgerfrontapi.service.question.QuestionMapper;
import org.open4goods.nudgerfrontapi.service.question.QuestionService;
import org.open4goods.nudgerfrontapi.service.question.RateLimitService;
import org.open4goods.services.captcha.service.HcaptchaService;
import org.open4goods.services.productrepository.question.QuestionRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;


/**
 * HTTP-level tests of {@link QuestionsController} and {@link QuestionsEditorController}: disabled flag (404),
 * missing captcha (400, before anything else), 4th question of an IP (429), the public pages without private data.
 */
class QuestionsControllerTest {

    private QuestionRepository repository;
    private QuestionsProperties properties;
    private HcaptchaService hcaptcha;
    private RateLimitProperties rateLimit;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = mock(QuestionRepository.class);
        properties = new QuestionsProperties();
        properties.setEnabled(true);
        hcaptcha = mock(HcaptchaService.class);
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setEnabled(true);
        when(verticals.getConfigById("lave-linge")).thenReturn(vertical);
        when(repository.save(any(QuestionRequest.class))).thenAnswer(i -> i.getArgument(0));
        rateLimit = new RateLimitProperties();
        QuestionService service = new QuestionService(repository, properties, hcaptcha, verticals,
                mock(QuestionMailService.class));
        QuestionMapper mapper = new QuestionMapper();
        RateLimitService limiter = new RateLimitService(rateLimit);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new QuestionsController(service, mapper, limiter),
                        new QuestionsEditorController(service, mapper))
                .setConversionService(EditionConversion.service())
                .setControllerAdvice(new QuestionsExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter())
                .build();
    }

    private static final String VALID = "{\"verticalId\":\"lave-linge\",\"question\":\"Quel lave-linge choisir pour quatre ?\","
            + "\"h-captcha-response\":\"tok\"}";

    @Test
    void submit_valid_is201WithToken() throws Exception {
        mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.trackingToken").isString());
    }

    @Test
    void submit_missingCaptcha_is400AndNothingIsDone() throws Exception {
        String noCaptcha = "{\"verticalId\":\"lave-linge\",\"question\":\"Quel lave-linge choisir pour quatre ?\"}";

        mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON)
                .content(noCaptcha)).andExpect(status().isBadRequest());
        verifyNoInteractions(hcaptcha);
        verify(repository, never()).save(any());
    }

    @Test
    void submit_rejectedCaptcha_is400() throws Exception {
        doThrow(new SecurityException("bad")).when(hcaptcha).verifyRecaptcha(anyString(), anyString());

        mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isBadRequest());
        verify(repository, never()).save(any());
    }

    @Test
    void submit_fourthQuestionOfTheSameIp_is429() throws Exception {
        when(repository.countByIpSince(anyString(), anyLong())).thenReturn(0L, 1L, 2L, 3L);
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON)
                    .content(VALID).header("X-Real-Ip", "9.9.9.9")).andExpect(status().isCreated());
        }

        mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON)
                .content(VALID).header("X-Real-Ip", "9.9.9.9")).andExpect(status().isTooManyRequests());
    }

    @Test
    void rateLimit_perMinuteApplies_to429() throws Exception {
        rateLimit.setAnonymous(1);
        // new limiter is built in setUp from the shared properties object: the limit is read at call time
        mockMvc.perform(get("/questions/similar").param("q", "lave").param("edition", "fr-FR")
                .header("X-Real-Ip", "8.8.8.8")).andExpect(status().isOk());
        mockMvc.perform(get("/questions/similar").param("q", "lave").param("edition", "fr-FR")
                .header("X-Real-Ip", "8.8.8.8")).andExpect(status().isTooManyRequests());
    }

    @Test
    void disabledFlag_everyEndpointIs404() throws Exception {
        properties.setEnabled(false);

        mockMvc.perform(post("/questions").param("edition", "fr-FR").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/questions/similar").param("q", "x").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/questions/suivi/" + "a".repeat(43)).param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/questions/pages").param("edition", "fr-FR")).andExpect(status().isNotFound());
        mockMvc.perform(get("/questions/pages/lave-linge/x").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/questions/editor").param("edition", "fr-FR")).andExpect(status().isNotFound());
        mockMvc.perform(post("/questions/editor/id1/approve").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(hcaptcha);
        verify(repository, never()).save(any());
    }

    @Test
    void tracking_neverExposesPrivateFields() throws Exception {
        QuestionRequest r = new QuestionRequest();
        r.setTrackingToken("a".repeat(43));
        r.setStatus(QuestionStatus.AWAITING_REVIEW);
        r.setQuestion("texte prive");
        r.setEmail("v@example.com");
        r.setIpHash("hash");
        r.setReformulation("Reformulation publique");
        when(repository.findByTrackingToken("a".repeat(43))).thenReturn(Optional.of(r));

        String body = mockMvc.perform(get("/questions/suivi/" + "a".repeat(43)).param("edition", "fr-FR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("awaiting_review"))
                .andExpect(jsonPath("$.reformulation").value("Reformulation publique")).andReturn().getResponse()
                .getContentAsString();

        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("texte prive", "v@example.com", "hash");
    }

    @Test
    void tracking_showsQueuedAndFailed_withoutInternalDetails() throws Exception {
        QuestionRequest r = new QuestionRequest();
        r.setTrackingToken("a".repeat(43));
        r.setStatus(QuestionStatus.SUBMITTED);
        r.setQueuedReason("budget");
        r.setRunId("run-secret");
        when(repository.findByTrackingToken("a".repeat(43))).thenReturn(Optional.of(r));

        String queued = mockMvc.perform(get("/questions/suivi/" + "a".repeat(43)).param("edition", "fr-FR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.queued").value(true)).andReturn().getResponse()
                .getContentAsString();
        org.assertj.core.api.Assertions.assertThat(queued).doesNotContain("budget", "run-secret");

        r.setQueuedReason(null);
        r.setStatus(QuestionStatus.FAILED);
        r.setFailureReason("Sortie invalide : motif interne");
        String failed = mockMvc.perform(get("/questions/suivi/" + "a".repeat(43)).param("edition", "fr-FR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("failed"))
                .andExpect(jsonPath("$.queued").value(false)).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(failed).doesNotContain("motif interne", "run-secret");
    }

    @Test
    void publishedPage_servesTheArticleOnly() throws Exception {
        QuestionRequest r = new QuestionRequest();
        r.setVerticalId("lave-linge");
        r.setSlug("s");
        r.setStatus(QuestionStatus.PUBLISHED);
        r.setQuestion("texte prive");
        r.setArticleJson("{\"title\":\"Titre\"}");
        r.setPublishedAt(5L);
        when(repository.findPublished("lave-linge", "s")).thenReturn(Optional.of(r));

        String body = mockMvc.perform(get("/questions/pages/lave-linge/s").param("edition", "fr-FR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.article.title").value("Titre")).andReturn().getResponse()
                .getContentAsString();

        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("texte prive");
        mockMvc.perform(get("/questions/pages/lave-linge/absent").param("edition", "fr-FR"))
                .andExpect(status().isNotFound());
    }

    @Test
    void editorReject_requiresAReason() throws Exception {
        mockMvc.perform(post("/questions/editor/id1/reject").param("edition", "fr-FR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"motif\":\"\"}")).andExpect(status().isBadRequest());
    }
}
