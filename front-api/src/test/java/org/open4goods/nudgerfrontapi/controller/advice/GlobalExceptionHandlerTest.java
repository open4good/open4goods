package org.open4goods.nudgerfrontapi.controller.advice;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.open4goods.nudgerfrontapi.config.EditionWebConfig;
import org.open4goods.nudgerfrontapi.controller.api.BrandsController;
import org.open4goods.nudgerfrontapi.service.BrandPageService;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    @Test
    void handleResponseStatusException_404_LogsWithoutStackTrace(CapturedOutput output) {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry simpleRegistry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        GlobalExceptionHandler globalExceptionHandler = new GlobalExceptionHandler(simpleRegistry);

        ResponseStatusException ex = new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        
        ProblemDetail pd = globalExceptionHandler.handleResponseStatusException(ex);
        
        assertThat(pd.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(output.getOut()).contains("Resource not found");
        // Ensure stack trace is NOT logged (checking for a line typical in stack trace)
        assertThat(output.getOut()).doesNotContain("at org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandlerTest");
    }

    @Test
    void handleResponseStatusException_500_LogsWithStackTrace(CapturedOutput output) {
         io.micrometer.core.instrument.simple.SimpleMeterRegistry simpleRegistry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        GlobalExceptionHandler globalExceptionHandler = new GlobalExceptionHandler(simpleRegistry);

        ResponseStatusException ex = new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

        ProblemDetail pd = globalExceptionHandler.handleResponseStatusException(ex);

        assertThat(pd.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(output.getOut()).contains("Internal error");
        // Ensure stack trace IS logged
        assertThat(output.getOut()).contains("at org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandlerTest");
    }

    /** GOU-4376: contract of the {@code edition} parameter, with the converter and the interceptor of the application. */
    @Test
    void unknownEditionIsABadRequestAndTheFormerFrenchParameterStillWorks() throws Exception {
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(WebMvc.class, EditionWebConfig.class, GlobalExceptionHandler.class, BrandsController.class);
            context.refresh();
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).build();

            mockMvc.perform(get("/brands/slugs").param("edition", "xx-YY"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'edition'"))
                    .andExpect(content().string(not(containsString("org.open4goods"))));
            mockMvc.perform(get("/brands/slugs").param("domainLanguage", "en")).andExpect(status().isBadRequest());
            mockMvc.perform(get("/brands/slugs").param("domainLanguage", "fr")).andExpect(status().isOk());
            mockMvc.perform(get("/brands/slugs").param("edition", "de-AT")).andExpect(status().isOk());
            mockMvc.perform(get("/brands/slugs").param("edition", "")).andExpect(status().isOk());
            mockMvc.perform(get("/brands/slugs")).andExpect(status().isOk());

            assertThat(context.getBean(MeterRegistry.class).get("api.exceptions").tag("type", "invalid_parameter")
                    .counter().count()).isEqualTo(1);
        }
    }

    @EnableWebMvc
    static class WebMvc {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        BrandPageService brandPageService() {
            return mock(BrandPageService.class);
        }
    }
}
