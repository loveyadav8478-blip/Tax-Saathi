package com.localinvoice.status;

import com.localinvoice.AppProperties;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

@Service
public class SystemStatusService {

    private static final Logger log = LoggerFactory.getLogger(SystemStatusService.class);

    private final Flyway flyway;
    private final OllamaApi ollamaApi;
    private final AppProperties properties;

    public SystemStatusService(Flyway flyway, OllamaApi ollamaApi, AppProperties properties) {
        this.flyway = flyway;
        this.ollamaApi = ollamaApi;
        this.properties = properties;
    }

    public SystemStatus currentStatus() {
        String schemaVersion = flyway.info().current().getVersion().getVersion();

        Set<String> installedModels;
        try {
            installedModels = fetchInstalledModels();
        } catch (RestClientException e) {
            log.warn("Ollama is not reachable: {}", e.getMessage());
            return new SystemStatus(schemaVersion, false, List.of(), properties.candidateModels());
        }

        List<String> installed = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String candidate : properties.candidateModels()) {
            if (installedModels.contains(withTag(candidate))) {
                installed.add(candidate);
            } else {
                missing.add(candidate);
            }
        }
        return new SystemStatus(schemaVersion, true, installed, missing);
    }

    private Set<String> fetchInstalledModels() {
        Set<String> names = new HashSet<>();
        for (OllamaApi.Model model : ollamaApi.listModels().models()) {
            names.add(model.name());
        }
        return names;
    }

    /** Ollama reports "phi4-mini" as "phi4-mini:latest". */
    private static String withTag(String modelName) {
        if (modelName.contains(":")) {
            return modelName;
        }
        return modelName + ":latest";
    }
}
