package com.localinvoice.offline;

import com.localinvoice.FakeOllama;
import com.localinvoice.FakeOllama.Reply;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs inside the container of {@link OfflineIT}, where no network exists. It starts the finished
 * app and takes one invoice from the upload to the Excel file, the way a person would.
 */
public final class OfflineFlow {

    static final String SUCCESS = "The whole flow worked without a network.";

    private static final String APP = "http://127.0.0.1:8080";
    private static final JsonMapper JSON = new JsonMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String HEADER = """
            {"a_supplierName": "Sample Backwater Electricals", "b_supplierGstin": "32BBBBB0000B1Z2",
             "c_buyerGstin": "32AAAAA0000A1ZB", "d_invoiceNumber": "SBE/26-27/0142", "e_invoiceDate": "05/11/2026",
             "f_placeOfSupply": "Kerala (32)", "g_taxableValue": "8,341.50", "h_cgst": "750.74", "i_sgst": "750.74",
             "j_igst": "", "k_cess": "", "l_roundOff": "", "m_total": "9,842.98"}
            """;

    /** The second item has the wrong quantity, so a person has to correct it. */
    private static final String LINES = """
            {"a_lines": [
             {"a_description": "LED tube light, 20 W", "b_hsn": "9405", "c_quantity": "12", "d_rate": "285.00",
              "e_taxableValue": "3,420.00", "f_gstRate": "18", "g_cgst": "307.80", "h_sgst": "307.80", "i_igst": ""},
             {"a_description": "Copper wire, 1.5 sq mm, 90 m coil", "b_hsn": "8544", "c_quantity": "12",
              "d_rate": "1,640.50", "e_taxableValue": "4,921.50", "f_gstRate": "18", "g_cgst": "442.94",
              "h_sgst": "442.94", "i_igst": ""}]}
            """;

    private OfflineFlow() {
    }

    /**
     * @param args the app's jar, the PDF to upload, and where to write the Excel file
     */
    public static void main(String[] args) throws Exception {
        requireNoNetwork();
        FakeOllama ollama = new FakeOllama(11434);
        ollama.answerWith(request -> Reply.of(FakeOllama.asksForLines(request) ? LINES : HEADER));
        Process app = new ProcessBuilder("java", "-jar", args[0]).inheritIO().start();
        try {
            run(Path.of(args[1]), Path.of(args[2]));
            System.out.println(SUCCESS);
        } finally {
            app.destroy();
            app.waitFor();
            ollama.stop();
        }
    }

    private static void requireNoNetwork() throws IOException {
        List<String> outside = NetworkInterface.networkInterfaces()
                .filter(network -> !network.getName().equals("lo")).filter(OfflineFlow::isUp)
                .map(NetworkInterface::getName).toList();
        require(outside.isEmpty(), "There is a network: " + outside);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("1.1.1.1", 443), 2000);
        } catch (IOException e) {
            return;
        }
        throw new IllegalStateException("The internet is reachable, so this test would prove nothing");
    }

    private static boolean isUp(NetworkInterface network) {
        try {
            return network.isUp();
        } catch (IOException e) {
            return true;
        }
    }

    private static void run(Path pdf, Path excelFile) throws Exception {
        waitUntil("the app starts", Duration.ofMinutes(3), () -> isReachable("/api/clients"));
        String page = text(send(get("/"), 200));
        require(page.contains("assets/app.js") && !page.contains("://"), "The page loads something from outside");
        send(get("/assets/app.js"), 200);

        long client = json(send(post("/api/clients",
                "{\"name\": \"Demo Traders\", \"gstin\": \"32AAAAA0000A1ZB\"}"), 201)).get("id").longValue();
        String clientPath = "/api/clients/" + client;
        long period = json(send(post(clientPath + "/periods", "{\"period\": \"2026-12\"}"), 201))
                .get("id").longValue();
        String monthPath = clientPath + "/periods/" + period;
        send(upload(monthPath + "/documents", pdf), 202);
        waitUntil("the invoice is read", Duration.ofMinutes(2), () -> status(monthPath).equals("NEEDS_REVIEW"));

        String invoicePath = clientPath + "/invoices/" + document(monthPath).get("invoiceId").longValue();
        ObjectNode view = (ObjectNode) json(send(get(invoicePath), 200));
        ObjectNode edit = JSON.createObjectNode().put("version", view.at("/invoice/version").intValue());
        edit.set("lines", view.get("lines"));
        ((ObjectNode) edit.at("/lines/1")).put("quantity", "3");
        ObjectNode fields = (ObjectNode) view.get("invoice");
        fields.remove(List.of("id", "documentId", "financialYear", "status", "version"));
        edit.set("invoice", fields);
        JsonNode corrected = json(send(request(invoicePath).header("Content-Type", "application/json")
                .method("PATCH", BodyPublishers.ofString(edit.toString())), 200));
        require(corrected.at("/invoice/status").stringValue().equals("CLEAN"), "Still not clean: " + corrected);

        send(post(invoicePath + "/approve", "{\"version\": " + corrected.at("/invoice/version") + "}"), 200);
        Files.write(excelFile, send(post(monthPath + "/export.xlsx", ""), 200).body());
        require(status(monthPath).equals("EXPORTED"), "Not marked as exported");
    }

    private static JsonNode document(String monthPath) {
        return json(send(get(monthPath + "/documents"), 200)).get(0);
    }

    private static String status(String monthPath) {
        return document(monthPath).get("status").stringValue();
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(APP + path));
    }

    private static HttpRequest.Builder get(String path) {
        return request(path).GET();
    }

    private static HttpRequest.Builder post(String path, String json) {
        return request(path).header("Content-Type", "application/json").POST(BodyPublishers.ofString(json));
    }

    private static HttpRequest.Builder upload(String path, Path pdf) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--part\r\nContent-Disposition: form-data; name=\"files\"; filename=\"invoice.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(Files.readAllBytes(pdf));
        body.writeBytes("\r\n--part--\r\n".getBytes(StandardCharsets.US_ASCII));
        return request(path).header("Content-Type", "multipart/form-data; boundary=part")
                .POST(BodyPublishers.ofByteArray(body.toByteArray()));
    }

    private static HttpResponse<byte[]> send(HttpRequest.Builder request, int expectedStatus) {
        try {
            HttpResponse<byte[]> response = HTTP.send(request.build(), BodyHandlers.ofByteArray());
            require(response.statusCode() == expectedStatus, response + " " + text(response));
            return response;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static boolean isReachable(String path) {
        try {
            send(get(path), 200);
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private static String text(HttpResponse<byte[]> response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    private static JsonNode json(HttpResponse<byte[]> response) {
        return JSON.readTree(response.body());
    }

    private static void waitUntil(String what, Duration limit, BooleanSupplier condition)
            throws InterruptedException {
        long end = System.nanoTime() + limit.toNanos();
        while (!condition.getAsBoolean()) {
            require(System.nanoTime() < end, "Waited too long until " + what);
            Thread.sleep(500);
        }
    }

    private static void require(boolean condition, String problem) {
        if (!condition) {
            throw new IllegalStateException(problem);
        }
    }
}
