package com.localinvoice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Uses a tiny stand-in for Ollama, so the tests need neither Ollama nor a GPU. */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class SystemStatusTest {

    private static HttpServer fakeOllama;

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void startFakeOllama(DynamicPropertyRegistry registry) throws IOException {
        fakeOllama = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        fakeOllama.createContext("/api/tags", exchange -> {
            byte[] body = """
                    {"models": [{"name": "phi4-mini:latest"}, {"name": "qwen3:4b"}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        fakeOllama.start();
        registry.add("spring.ai.ollama.base-url",
                () -> "http://127.0.0.1:" + fakeOllama.getAddress().getPort());
    }

    @AfterAll
    static void stopFakeOllama() {
        fakeOllama.stop(0);
    }

    @Test
    void reportsSchemaVersionAndCandidateModels() throws Exception {
        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value("4"))
                .andExpect(jsonPath("$.ollamaReachable").value(true))
                .andExpect(jsonPath("$.installedCandidates[0]").value("phi4-mini"))
                .andExpect(jsonPath("$.missingCandidates.length()").value(2));
    }
}
