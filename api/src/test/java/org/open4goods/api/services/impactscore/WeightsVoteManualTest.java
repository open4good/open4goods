package org.open4goods.api.services.impactscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.open4goods.api.config.yml.VerticalsGenerationConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.evaluation.config.EvaluationConfig;
import org.open4goods.services.evaluation.service.EvaluationService;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.service.PromptService;
import org.open4goods.services.prompt.service.provider.ClaudeCliProvider;
import org.open4goods.services.prompt.service.provider.ProviderRegistry;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * The Claude part of a weights vote, run by hand from a host where the {@code claude} command is connected
 * (GOU-5819). Never runs in CI: <b>it calls the real model</b>. The API server does not run it: it must not start
 * commands. Command and properties: {@code docs/ai_impact_score_generation.md}.
 *
 * <p>It is the service of the server, on the shipped verticals: same prompt, same checks, same files, same resume. It
 * fails when a run stays incomplete.
 */
@EnabledIfSystemProperty(named = "impactscore.vote.vertical", matches = ".+")
class WeightsVoteManualTest {

    private static String property(String name, String defaultValue) {
        return StringUtils.defaultIfBlank(System.getProperty("impactscore.vote." + name), defaultValue);
    }

    private static String required(String name) {
        String value = property(name, null);
        assertThat(value).as("-Dimpactscore.vote." + name + " is required").isNotNull();
        return value;
    }

    private static List<String> list(String name, String defaultValue) {
        return List.of(StringUtils.split(property(name, defaultValue), ", "));
    }

    @Test
    void vote() throws Exception {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        VerticalConfig vertical = verticals.getConfigById(required("vertical"));
        assertThat(vertical).as("Unknown vertical").isNotNull();
        PromptServiceConfig prompts = new PromptServiceConfig();
        prompts.setEnabled(true);
        prompts.setPromptsTemplatesFolder(required("prompts"));
        VerticalsGenerationConfig config = new VerticalsGenerationConfig();
        // Paid answers: never a default under target/, which a build erases
        config.setProposalsFolder(Path.of(required("output")).toAbsolutePath().toString());
        ClaudeCliProvider claude = new ClaudeCliProvider(property("command", "claude"),
                Duration.ofMinutes(Long.parseLong(property("timeout-minutes", "20"))),
                Double.valueOf(property("max-budget-usd", "3")));
        PromptService promptService = new PromptService(prompts, new SerialisationService(),
                new EvaluationService(new EvaluationConfig()), new SimpleMeterRegistry(),
                new ProviderRegistry(List.of(claude)));

        WeightsProposalService.VoteResult vote = new WeightsProposalService(config, promptService,
                () -> new ProposalChecker(new HttpEvidence()), verticals).vote(vertical, list("candidates", ""),
                        list("excluded", ""), list("models", "CLAUDE_CLI:claude-opus-5-6"),
                        Integer.valueOf(property("runs", "1")),
                        LocalDate.parse(property("date", LocalDate.now().toString())));

        // Standard output: the test log settings hide our INFO lines
        vote.proposals().forEach(p -> System.out.printf("%s #%d: %s %s %s%n", p.modelSpec(), p.run(), p.status(),
                StringUtils.defaultString(p.error()), p.rejections()));
        System.out.printf("Proposals in %s, consumption %s%n", vote.folder(), vote.statistics().usage());
        assertThat(vote.proposals()).as("Incomplete runs: send the same command to run them again")
                .noneMatch(p -> p.status() == WeightsProposal.Status.INCOMPLETE);
    }
}
