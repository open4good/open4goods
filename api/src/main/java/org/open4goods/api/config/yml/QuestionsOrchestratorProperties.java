package org.open4goods.api.config.yml;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the visitor questions orchestrator (ADR 0023, section 2). The feature is off by default: a feature
 * flag enables it on beta, production stays disabled until the owner decides otherwise.
 */
@ConfigurationProperties(prefix = "questions.orchestrator")
public class QuestionsOrchestratorProperties {

    /** Whether the orchestrator runs. */
    private boolean enabled = false;
    /** Base URL of the agent runner. */
    private String runnerUrl = "http://127.0.0.1:8095";
    /** Bearer token of the agent runner. */
    private String runnerToken = "";
    /** Provider driven by the runner: {@code claude-code} or {@code codex}. */
    private String provider = "claude-code";
    /** Model of the grill run. */
    private String grillModel = "claude-haiku-5-5";
    /** Model of the article run. */
    private String articleModel = "claude-sonnet-5-5";
    /** URL of the internal MCP listener the runs may call. */
    private String mcpUrl = "http://127.0.0.1:8091/mcp";
    /** Bearer token for the MCP listener, empty when the listener needs none. */
    private String mcpToken = "";
    /** Version of the prompt set under {@code classpath:questions/}. */
    private String promptVersion = "v1";
    /** Public site origin, used to recognise own links. */
    private String siteOrigin = "https://nudger.fr";
    /** Grill runs per day. */
    private int dailyGrillRuns = 30;
    /** Article runs per day. */
    private int dailyArticleRuns = 10;
    /** Monthly budget in USD, {@code 0} for no budget cap. */
    private BigDecimal monthlyBudgetUsd = new BigDecimal("150");
    /** Cost booked for a run whose cost the CLI does not report. */
    private BigDecimal estimatedGrillCostUsd = new BigDecimal("0.05");
    /** Cost booked for an article run whose cost the CLI does not report. */
    private BigDecimal estimatedArticleCostUsd = new BigDecimal("1.50");
    /** Spend ceiling passed to a grill run. */
    private BigDecimal grillMaxBudgetUsd = new BigDecimal("0.50");
    /** Spend ceiling passed to an article run. */
    private BigDecimal articleMaxBudgetUsd = new BigDecimal("3.00");
    /** Wall-clock timeout of a grill run. */
    private Duration grillTimeout = Duration.ofMinutes(3);
    /** Wall-clock timeout of an article run. */
    private Duration articleTimeout = Duration.ofMinutes(12);
    /** Delay between two polls of the queue. */
    private Duration pollInterval = Duration.ofSeconds(15);
    /** Duration of a lease; a dead instance releases the request when it ends. */
    private Duration leaseDuration = Duration.ofMinutes(2);
    /** A grill unanswered after this delay expires. */
    private Duration grillExpiry = Duration.ofDays(7);
    /** Requests handled per poll and status. */
    private int batchSize = 10;
    /** Hosts (and their sub-domains) that are merchants: never cited, even as a source. */
    private List<String> merchantHosts = List.of("amazon.", "cdiscount.", "fnac.", "darty.", "boulanger.", "ebay.",
            "rakuten.", "leclerc", "carrefour.", "auchan.", "ldlc.", "materiel.net", "backmarket.", "rueducommerce.",
            "aliexpress.", "backmarket", "idealo.", "leguide.", "shopping.google.");

    /** @return whether the orchestrator runs */
    public boolean isEnabled() { return enabled; }
    /** @param enabled whether the orchestrator runs */
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    /** @return runner base URL */
    public String getRunnerUrl() { return runnerUrl; }
    /** @param runnerUrl runner base URL */
    public void setRunnerUrl(String runnerUrl) { this.runnerUrl = runnerUrl; }
    /** @return runner bearer token */
    public String getRunnerToken() { return runnerToken; }
    /** @param runnerToken runner bearer token */
    public void setRunnerToken(String runnerToken) { this.runnerToken = runnerToken; }
    /** @return runner provider */
    public String getProvider() { return provider; }
    /** @param provider runner provider */
    public void setProvider(String provider) { this.provider = provider; }
    /** @return grill model */
    public String getGrillModel() { return grillModel; }
    /** @param grillModel grill model */
    public void setGrillModel(String grillModel) { this.grillModel = grillModel; }
    /** @return article model */
    public String getArticleModel() { return articleModel; }
    /** @param articleModel article model */
    public void setArticleModel(String articleModel) { this.articleModel = articleModel; }
    /** @return MCP URL */
    public String getMcpUrl() { return mcpUrl; }
    /** @param mcpUrl MCP URL */
    public void setMcpUrl(String mcpUrl) { this.mcpUrl = mcpUrl; }
    /** @return MCP token */
    public String getMcpToken() { return mcpToken; }
    /** @param mcpToken MCP token */
    public void setMcpToken(String mcpToken) { this.mcpToken = mcpToken; }
    /** @return prompt version */
    public String getPromptVersion() { return promptVersion; }
    /** @param promptVersion prompt version */
    public void setPromptVersion(String promptVersion) { this.promptVersion = promptVersion; }
    /** @return site origin */
    public String getSiteOrigin() { return siteOrigin; }
    /** @param siteOrigin site origin */
    public void setSiteOrigin(String siteOrigin) { this.siteOrigin = siteOrigin; }
    /** @return daily grill runs */
    public int getDailyGrillRuns() { return dailyGrillRuns; }
    /** @param dailyGrillRuns daily grill runs */
    public void setDailyGrillRuns(int dailyGrillRuns) { this.dailyGrillRuns = dailyGrillRuns; }
    /** @return daily article runs */
    public int getDailyArticleRuns() { return dailyArticleRuns; }
    /** @param dailyArticleRuns daily article runs */
    public void setDailyArticleRuns(int dailyArticleRuns) { this.dailyArticleRuns = dailyArticleRuns; }
    /** @return monthly budget */
    public BigDecimal getMonthlyBudgetUsd() { return monthlyBudgetUsd; }
    /** @param monthlyBudgetUsd monthly budget */
    public void setMonthlyBudgetUsd(BigDecimal monthlyBudgetUsd) { this.monthlyBudgetUsd = monthlyBudgetUsd; }
    /** @return estimated grill cost */
    public BigDecimal getEstimatedGrillCostUsd() { return estimatedGrillCostUsd; }
    /** @param estimatedGrillCostUsd estimated grill cost */
    public void setEstimatedGrillCostUsd(BigDecimal estimatedGrillCostUsd) { this.estimatedGrillCostUsd = estimatedGrillCostUsd; }
    /** @return estimated article cost */
    public BigDecimal getEstimatedArticleCostUsd() { return estimatedArticleCostUsd; }
    /** @param estimatedArticleCostUsd estimated article cost */
    public void setEstimatedArticleCostUsd(BigDecimal estimatedArticleCostUsd) { this.estimatedArticleCostUsd = estimatedArticleCostUsd; }
    /** @return grill budget ceiling */
    public BigDecimal getGrillMaxBudgetUsd() { return grillMaxBudgetUsd; }
    /** @param grillMaxBudgetUsd grill budget ceiling */
    public void setGrillMaxBudgetUsd(BigDecimal grillMaxBudgetUsd) { this.grillMaxBudgetUsd = grillMaxBudgetUsd; }
    /** @return article budget ceiling */
    public BigDecimal getArticleMaxBudgetUsd() { return articleMaxBudgetUsd; }
    /** @param articleMaxBudgetUsd article budget ceiling */
    public void setArticleMaxBudgetUsd(BigDecimal articleMaxBudgetUsd) { this.articleMaxBudgetUsd = articleMaxBudgetUsd; }
    /** @return grill timeout */
    public Duration getGrillTimeout() { return grillTimeout; }
    /** @param grillTimeout grill timeout */
    public void setGrillTimeout(Duration grillTimeout) { this.grillTimeout = grillTimeout; }
    /** @return article timeout */
    public Duration getArticleTimeout() { return articleTimeout; }
    /** @param articleTimeout article timeout */
    public void setArticleTimeout(Duration articleTimeout) { this.articleTimeout = articleTimeout; }
    /** @return poll interval */
    public Duration getPollInterval() { return pollInterval; }
    /** @param pollInterval poll interval */
    public void setPollInterval(Duration pollInterval) { this.pollInterval = pollInterval; }
    /** @return lease duration */
    public Duration getLeaseDuration() { return leaseDuration; }
    /** @param leaseDuration lease duration */
    public void setLeaseDuration(Duration leaseDuration) { this.leaseDuration = leaseDuration; }
    /** @return grill expiry */
    public Duration getGrillExpiry() { return grillExpiry; }
    /** @param grillExpiry grill expiry */
    public void setGrillExpiry(Duration grillExpiry) { this.grillExpiry = grillExpiry; }
    /** @return batch size */
    public int getBatchSize() { return batchSize; }
    /** @param batchSize batch size */
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    /** @return merchant host fragments */
    public List<String> getMerchantHosts() { return merchantHosts; }
    /** @param merchantHosts merchant host fragments */
    public void setMerchantHosts(List<String> merchantHosts) { this.merchantHosts = merchantHosts; }
}
