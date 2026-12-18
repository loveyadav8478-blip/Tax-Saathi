package com.localinvoice.offline;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.JsonNode;

/**
 * Proves the promise that nothing needs the internet. The database container has no network at all,
 * and the app shares its loopback interface, so the two can reach only each other. Only the model is
 * a stand-in, because a real one is too large for a test.
 */
class OfflineIT {

    private static final String JAVA_IMAGE = "eclipse-temurin:21-jre";

    @Test
    void takesAnInvoiceFromUploadToExcelWithoutANetwork() throws Exception {
        try (GenericContainer<?> postgres = new GenericContainer<>("postgres:17-alpine")
                .withNetworkMode("none")
                .withEnv("POSTGRES_USER", "invoices")
                .withEnv("POSTGRES_PASSWORD", "invoices")
                .waitingFor(Wait.forLogMessage(".*ready to accept connections.*", 2))) {
            postgres.start();
            try (GenericContainer<?> app = new GenericContainer<>(JAVA_IMAGE)
                    .withNetworkMode("container:" + postgres.getContainerId())
                    .withEnv("DB_URL", "jdbc:postgresql://127.0.0.1:5432/invoices")
                    .withCopyFileToContainer(MountableFile.forHostPath(builtJar()), "/test/app.jar")
                    .withCopyFileToContainer(MountableFile.forHostPath(
                            Path.of("samples", "synthetic", "pdfs", "01-same-state.pdf")), "/test/invoice.pdf")
                    .withCopyFileToContainer(locationOf(OfflineFlow.class), "/test/classes")
                    .withCopyFileToContainer(locationOf(JsonNode.class), "/test/lib/databind.jar")
                    .withCopyFileToContainer(locationOf(JsonParser.class), "/test/lib/core.jar")
                    .withCopyFileToContainer(locationOf(JsonInclude.class), "/test/lib/annotations.jar")
                    .withCommand("java", "-cp", "/test/classes:/test/lib/*", OfflineFlow.class.getName(),
                            "/test/app.jar", "/test/invoice.pdf", "/test/register.xlsx")
                    .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(6)))) {
                app.start();
                assertThat(app.getLogs()).contains(OfflineFlow.SUCCESS);
                app.copyFileFromContainer("/test/register.xlsx", OfflineIT::checkWorkbook);
            }
        }
    }

    private static Void checkWorkbook(InputStream file) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(file)) {
            Sheet register = workbook.getSheet("Purchase register");
            assertThat(register.getRow(4).getCell(1).getStringCellValue()).isEqualTo("SBE/26-27/0142");
            assertThat(register.getRow(5).getCell(11).getNumericCellValue()).isEqualTo(9842.98);
            assertThat(workbook.getSheet("Items").getRow(5).getCell(6).getNumericCellValue()).isEqualTo(3);
        }
        return null;
    }

    private static Path builtJar() throws IOException {
        try (Stream<Path> files = Files.list(Path.of("target"))) {
            List<Path> jars = files.filter(file -> file.toString().endsWith(".jar")).toList();
            assertThat(jars).as("the app's jar, built by \"mvnw verify\"").hasSize(1);
            return jars.getFirst();
        }
    }

    private static MountableFile locationOf(Class<?> type) throws URISyntaxException {
        return MountableFile.forHostPath(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()));
    }
}
