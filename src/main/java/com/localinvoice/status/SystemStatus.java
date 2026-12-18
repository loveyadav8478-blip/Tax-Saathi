package com.localinvoice.status;

import java.util.List;

/** What a developer needs to know before working: is everything the app depends on ready? */
public record SystemStatus(
        String schemaVersion,
        boolean ollamaReachable,
        List<String> installedCandidates,
        List<String> missingCandidates) {
}
