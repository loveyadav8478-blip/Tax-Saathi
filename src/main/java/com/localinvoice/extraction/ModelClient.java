package com.localinvoice.extraction;

import com.localinvoice.AppProperties;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Component;

/** The only class that talks to the local model. */
@Component
class ModelClient {

    private static final Logger log = LoggerFactory.getLogger(ModelClient.class);

    /** Ollama treats a number above the model's layer count as "all layers". */
    private static final int ALL_LAYERS = 99;

    record Answer(String text, boolean cutOff) {
    }

    private final ChatModel chatModel;
    private final AppProperties.Extraction settings;
    private volatile boolean useWholeGpu;

    ModelClient(ChatModel chatModel, AppProperties properties) {
        this.chatModel = chatModel;
        this.settings = properties.extraction();
        this.useWholeGpu = settings.forceGpu();
    }

    /** The answer follows the shape of the given record, because Ollama enforces the schema. */
    Answer ask(List<Message> messages, Class<? extends Record> answerType) {
        Map<String, Object> schema = AnswerFormat.schemaOf(answerType);
        try {
            return call(messages, schema, useWholeGpu);
        } catch (RuntimeException e) {
            if (isUnreachable(e)) {
                throw new IllegalStateException("The AI model could not be reached. Is Ollama running?", e);
            }
            if (isTimeout(e)) {
                throw new IllegalStateException("The AI model took too long to answer.", e);
            }
            if (!useWholeGpu) {
                throw e;
            }
            // Most likely the model does not fit on the GPU, so let Ollama decide how to split it.
            log.warn("The model failed with every layer on the GPU. Trying Ollama's own choice.", e);
            Answer answer = call(messages, schema, false);
            useWholeGpu = false;
            return answer;
        }
    }

    private Answer call(List<Message> messages, Map<String, Object> schema, boolean wholeGpu) {
        OllamaChatOptions.Builder options = OllamaChatOptions.builder();
        options.model(settings.model());
        options.temperature(0.0);
        options.numCtx(settings.contextTokens());
        options.numPredict(settings.maxAnswerTokens());
        options.format(schema);
        options.disableThinking();
        if (wholeGpu) {
            options.numGPU(ALL_LAYERS);
        }
        ChatResponse response = chatModel.call(new Prompt(messages, options.build()));
        Generation generation = response.getResult();
        String text = generation.getOutput().getText();
        boolean cutOff = "length".equalsIgnoreCase(generation.getMetadata().getFinishReason());
        return new Answer(text == null ? "" : text, cutOff);
    }

    private static boolean isUnreachable(Throwable error) {
        return hasCause(error, "ConnectException");
    }

    private static boolean isTimeout(Throwable error) {
        return hasCause(error, "TimeoutException");
    }

    /** Compares names, because each HTTP library brings its own exception classes. */
    private static boolean hasCause(Throwable error, String nameEnding) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause.getClass().getSimpleName().endsWith(nameEnding)) {
                return true;
            }
        }
        return false;
    }
}
