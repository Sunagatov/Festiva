package com.festiva.ai;

import dev.langchain4j.service.AiServices;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Run with:
 *   AI_ENABLED=true OPENAI_API_KEY=... AI_BASE_URL=https://api.openai.com/v1 \
 *   mvn test -Dtest=IcsNameExtractorServiceTest
 */
@EnabledIfEnvironmentVariable(named = "AI_ENABLED", matches = "true")
@SuppressWarnings("unused")
class IcsNameExtractorServiceTest {

    private IcsNameExtractorService buildService() {
        String apiKey  = System.getenv("OPENAI_API_KEY");
        String baseUrl = System.getenv().getOrDefault("AI_BASE_URL", "https://api.openai.com/v1");
        String model   = System.getenv().getOrDefault("AI_MODEL_NAME", "gpt-6-luna");
        return AiServices.builder(IcsNameExtractorService.class)
                .chatModel(new AiIcsNameExtractorConfig().openAiChatModel(apiKey, baseUrl, model))
                .build();
    }

    @Test
    void extractsNameFromRussianSummary() {
        String result = buildService().extractName("День рождения Юли");
        System.out.println("RU result: " + result);
        assertThat(result).isNotBlank();
    }

    @Test
    void extractsNameFromEnglishSummary() {
        String result = buildService().extractName("Birthday of John");
        System.out.println("EN result: " + result);
        assertThat(result).isNotBlank();
    }

    @Test
    void returnsOriginalWhenNoNameFound() {
        String result = buildService().extractName("Happy birthday!");
        System.out.println("Fallback result: " + result);
        assertThat(result).isNotBlank();
    }
}
