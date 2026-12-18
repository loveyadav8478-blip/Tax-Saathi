package com.localinvoice;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for Ollama, so the tests need neither Ollama nor a GPU. */
public class FakeOllama {

    public record Reply(int httpStatus, String text, String doneReason) {

        public static Reply of(String text) {
            return new Reply(200, text, "stop");
        }
    }

    private static final String EMPTY_HEADER = "{\"a_supplierName\": \"\"}";
    private static final JsonMapper JSON = new JsonMapper();

    private HttpServer server;
    private final List<JsonNode> requests = new ArrayList<>();
    private Function<JsonNode, Reply> answer = request -> Reply.of(asksForLines(request)
            ? "{\"a_lines\": []}" : EMPTY_HEADER);

    public FakeOllama() throws IOException {
        this(0);
    }

    public FakeOllama(int port) throws IOException {
        start(port);
    }

    private void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/api/chat", this::handle);
        server.start();
    }

    /** Comes back on the same port after stop(). */
    public void restart() {
        try {
            start(server.getAddress().getPort());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    public void answerWith(Function<JsonNode, Reply> newAnswer) {
        requests.clear();
        answer = newAnswer;
    }

    public List<JsonNode> requests() {
        return requests;
    }

    public static boolean asksForLines(JsonNode request) {
        return request.at("/format/properties/a_lines").isObject();
    }

    private synchronized void handle(HttpExchange exchange) throws IOException {
        JsonNode request = JSON.readTree(exchange.getRequestBody().readAllBytes());
        requests.add(request);
        Reply reply = answer.apply(request);
        Map<String, Object> body = reply.httpStatus() == 200
                ? Map.of("model", "test", "created_at", "2026-12-18T00:00:00Z", "done", true,
                        "done_reason", reply.doneReason(), "message", Map.of("role", "assistant", "content", reply.text()))
                : Map.of("error", reply.text());
        byte[] bytes = JSON.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(reply.httpStatus(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
