# Prompt Service

The **Prompt Service** is part of the [open4goods](https://github.com/open4good/open4goods) project. It provides capabilities to interact with generative AI services (OpenAI, Gemini, and Claude through its CLI) by loading prompt templates, evaluating them using Thymeleaf, and executing chat-based requests.

## Features

- Loads YAML prompt templates from a configurable folder.
- Supports multiple AI backends (OpenAI, Gemini, and Claude through its CLI).
- Evaluates dynamic variables in prompt templates.
- Returns both raw and parsed responses.

## Requirements

- Java 21 or higher
- Maven 3.6+
- Spring Boot

## Installation

Clone the repository and build using Maven:

```bash
git clone https://github.com/open4good/open4goods.git
cd open4goods/services/prompt
mvn clean install
```

## Usage

### Configuring the Service

Set the following properties (for example, in your `application.yml`):

```yaml
gen-ai-config:
  prompts-templates-folder: "src/main/resources/prompts"
  cache-templates: true
  enabled: true
```

For provider credentials and batch options, see `docs/genai.md` at the repository root.

### Calling the Service

Below is an example of using the service in your application:

```java
// Inject GenAiService via Spring
@Autowired
private GenAiService genAiService;

public void executePrompt() {
    Map<String, Object> variables = new HashMap<>();
    variables.put("username", "John Doe");

    try {
        PromptResponse<?> response = genAiService.prompt("impactscore-prompt", variables);
        System.out.println("Raw Response: " + response.getRaw());
    } catch (Exception e) {
        // Handle exceptions appropriately
        e.printStackTrace();
    }
}
```


### Prompt sample

A minimal prompt file. Every variable must be given by the caller: an unresolved one raises an exception.
`[[${X}]]` escapes HTML characters, `[(${X})]` does not. The prompt of the ImpactScore weights is described in
[docs/ai_impact_score_generation.md](../../docs/ai_impact_score_generation.md).

```yaml
key: "sample"
aiService: "GEMINI"            # OPEN_AI, GEMINI or CLAUDE_CLI
retrievalMode: "MODEL_WEB_SEARCH"
systemPrompt: |
  Answer in JSON only.
userPrompt: |
  Describe this category: [(${VERTICAL_NAME})]
options:
  model: "gemini-3.1-pro-preview"
  temperature: 0.2
  max_tokens: 4000
```

### Claude through the CLI

`CLAUDE_CLI` runs the `claude` command of the host, already signed in. It is off by default:

```yaml
gen-ai-config:
  claude-cli:
    enabled: true
    command: "claude"
    timeout-minutes: 20
    max-budget-usd: 2          # optional, per call
```

The command starts in an empty temporary folder with `--safe-mode`. Do not enable it on a server that runs as root.

### Consumption

Each provider result carries a `ProviderUsage` under `ProviderResult.META_USAGE`: input and output tokens (reasoning
included), reasoning tokens and web searches. A value the provider does not give is `null`.


### Testing

A minimal test configuration is provided in the test source folder. To run the tests:

```bash
mvn test
```

## Contributing

Contributions are welcome! Please submit a pull request or open an issue for any improvements or bugs.

## License

This project is licensed under the MIT License.
