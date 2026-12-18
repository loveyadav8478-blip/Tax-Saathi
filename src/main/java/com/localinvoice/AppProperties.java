package com.localinvoice;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app")
public record AppProperties(List<String> candidateModels, Path storageDir, Worker worker, Extraction extraction) {

    /**
     * @param retryDelay wait before the second attempt; each later attempt waits longer
     */
    public record Worker(boolean enabled, int maxAttempts, Duration retryDelay) {
    }

    /**
     * @param promptVersion   prefix of the files in resources/prompts
     * @param forceGpu        put every layer on the GPU instead of Ollama's cautious estimate
     * @param contextTokens   room for the question and the answer together
     * @param maxAnswerTokens an answer longer than this is cut off and flagged
     */
    public record Extraction(String model, String promptVersion, boolean forceGpu, int contextTokens,
            int maxAnswerTokens) {
    }

    public AppProperties with(String model, String promptVersion) {
        return new AppProperties(candidateModels, storageDir, worker, new Extraction(model, promptVersion,
                extraction.forceGpu(), extraction.contextTokens(), extraction.maxAnswerTokens()));
    }
}
