package com.localinvoice.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps every answer of the model on disk, so an interrupted benchmark goes on where it stopped. The
 * Java code around the model runs again each time, so a change in a rule shows at once and for free.
 *
 * <p>The files hold invoice data and stay beside the invoices.
 */
final class SavedAnswers implements ChatModel {

    /** One answer and the time it took when it was new. */
    record Saved(String text, String finishReason, long millis) {
    }

    /** Java shuffles small maps at every start, so the key needs a fixed order. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    private final ChatModel model;
    private final Path folder;
    private final String modelDigest;
    private boolean isLoaded;
    private long millis;

    /**
     * @param modelDigest identifies the exact model file, because "ollama pull" can replace it
     */
    SavedAnswers(ChatModel model, Path folder, String modelDigest) throws IOException {
        this.model = model;
        this.folder = Files.createDirectories(folder);
        this.modelDigest = modelDigest;
    }

    /** The model's time for everything asked since the last call of this method. */
    Duration takeDuration() {
        Duration duration = Duration.ofMillis(millis);
        millis = 0;
        return duration;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        Path file = folder.resolve(keyOf(prompt) + ".json");
        Saved saved = read(file);
        if (saved == null) {
            loadModel(prompt);
            long start = System.nanoTime();
            Generation answer = model.call(prompt).getResult();
            String text = answer.getOutput().getText();
            saved = new Saved(text == null ? "" : text, answer.getMetadata().getFinishReason(),
                    Duration.ofNanos(System.nanoTime() - start).toMillis());
            write(file, saved);
        }
        millis += saved.millis();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(saved.text()),
                ChatGenerationMetadata.builder().finishReason(saved.finishReason()).build())));
    }

    /** Loading takes seconds and happens once in a working day, so it must not count for the first invoice. */
    private void loadModel(Prompt prompt) {
        if (!isLoaded) {
            OllamaChatOptions options = (OllamaChatOptions) prompt.getOptions();
            OllamaChatOptions.Builder warmUp = OllamaChatOptions.builder();
            warmUp.model(options.getModel());
            warmUp.numCtx(options.getNumCtx());
            warmUp.numPredict(1);
            if (options.getNumGPU() != null) {
                warmUp.numGPU(options.getNumGPU());
            }
            model.call(new Prompt(List.of(new UserMessage("Hello")), warmUp.build()));
            isLoaded = true;
        }
    }

    private String keyOf(Prompt prompt) {
        OllamaChatOptions options = (OllamaChatOptions) prompt.getOptions();
        StringBuilder question = new StringBuilder(modelDigest);
        for (Object part : new Object[] {options.getModel(), options.getTemperature(), options.getNumCtx(),
                options.getNumPredict(), JSON.writeValueAsString(options.getFormat())}) {
            question.append('\n').append(part);
        }
        for (Message message : prompt.getInstructions()) {
            question.append('\n').append(message.getMessageType()).append('\n').append(message.getText());
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(question.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A file that was cut off by a crash counts as missing. */
    private static Saved read(Path file) {
        try {
            return Files.exists(file) ? JSON.readValue(Files.readString(file), Saved.class) : null;
        } catch (JacksonException | IOException e) {
            return null;
        }
    }

    private static void write(Path file, Saved saved) {
        try {
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, JSON.writeValueAsString(saved));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot save the model's answer", e);
        }
    }
}
