package org.open4goods.api.config;

import java.time.Clock;
import java.util.UUID;

import org.open4goods.api.config.yml.QuestionsOrchestratorProperties;
import org.open4goods.api.services.question.AgentRunnerClient;
import org.open4goods.api.services.question.ArticleValidator;
import org.open4goods.api.services.question.CatalogLookup;
import org.open4goods.api.services.question.ElasticCatalogLookup;
import org.open4goods.api.services.question.ElasticRunLedger;
import org.open4goods.api.services.question.HttpAgentRunnerClient;
import org.open4goods.api.services.question.QuestionOrchestrator;
import org.open4goods.api.services.question.QuestionOrchestratorScheduler;
import org.open4goods.api.services.question.QuestionPrompts;
import org.open4goods.api.services.question.QuestionStore;
import org.open4goods.api.services.question.RunLedger;
import org.open4goods.services.productrepository.question.QuestionRepository;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

/**
 * Wiring of the visitor questions orchestrator (ADR 0023). Off unless {@code questions.orchestrator.enabled=true}.
 */
@Configuration
@EnableConfigurationProperties(QuestionsOrchestratorProperties.class)
@ConditionalOnProperty(prefix = "questions.orchestrator", name = "enabled", havingValue = "true")
public class QuestionsOrchestratorConfig {

    @Bean
    QuestionRepository questionRepository(ElasticsearchOperations operations) {
        return new QuestionRepository(operations);
    }

    @Bean
    AgentRunnerClient agentRunnerClient(QuestionsOrchestratorProperties properties) {
        return new HttpAgentRunnerClient(properties);
    }

    @Bean
    RunLedger questionRunLedger(ElasticsearchOperations operations) {
        return new ElasticRunLedger(operations);
    }

    @Bean
    CatalogLookup questionCatalogLookup(ProductRepository productRepository, VerticalsConfigService verticalsConfigService) {
        return new ElasticCatalogLookup(productRepository, verticalsConfigService);
    }

    @Bean
    QuestionOrchestrator questionOrchestrator(QuestionRepository repository, AgentRunnerClient runner, RunLedger ledger,
            CatalogLookup catalog, QuestionsOrchestratorProperties properties) {
        QuestionPrompts prompts = new QuestionPrompts(properties.getPromptVersion());
        ArticleValidator validator = new ArticleValidator(catalog, properties.getMerchantHosts());
        return new QuestionOrchestrator(QuestionStore.of(repository), runner, ledger, prompts, validator, catalog,
                properties, Clock.systemUTC(), UUID.randomUUID().toString());
    }

    @Bean
    QuestionOrchestratorScheduler questionOrchestratorScheduler(QuestionOrchestrator orchestrator) {
        return new QuestionOrchestratorScheduler(orchestrator);
    }
}
