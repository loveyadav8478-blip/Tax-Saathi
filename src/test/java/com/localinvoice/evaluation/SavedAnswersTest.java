package com.localinvoice.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;

class SavedAnswersTest {

    @TempDir
    private Path folder;

    private final AtomicInteger calls = new AtomicInteger();
    private final ChatModel model = prompt -> {
        calls.incrementAndGet();
        return new ChatResponse(List.of(new Generation(new AssistantMessage("answer"),
                ChatGenerationMetadata.builder().finishReason("length").build())));
    };

    /** Every start of Java can order the same schema differently. */
    @Test
    void recognisesTheSameQuestionAfterARestart() throws IOException {
        ask("question", "type", "required");
        int first = calls.get();
        ChatResponse again = ask("question", "required", "type");
        assertThat(calls).hasValue(first);
        assertThat(again.getResult().getOutput().getText()).isEqualTo("answer");
        assertThat(again.getResult().getMetadata().getFinishReason()).isEqualTo("length");
        ask("another question", "type", "required");
        assertThat(calls.get()).isGreaterThan(first);
    }

    @Test
    void asksAgainWhenAFileWasCutOff() throws IOException {
        ask("question", "type", "required");
        int first = calls.get();
        try (Stream<Path> files = Files.list(folder)) {
            Files.writeString(files.findFirst().orElseThrow(), "{\"text\": \"ans");
        }
        ask("question", "type", "required");
        assertThat(calls.get()).isGreaterThan(first);
    }

    private ChatResponse ask(String question, String firstKey, String secondKey) throws IOException {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put(firstKey, "x");
        schema.put(secondKey, "x");
        OllamaChatOptions.Builder options = OllamaChatOptions.builder();
        options.model("m");
        options.format(schema);
        return new SavedAnswers(model, folder, "digest")
                .call(new Prompt(List.of(new UserMessage(question)), options.build()));
    }
}
