package com.emirhan;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class ApiServer {

    private static final int    PORT  = 8080;
    private static final String TABLE = "trafik-verileri";

    private static DynamoDbClient dynamoDb;

    public static void main(String[] args) throws IOException {
        dynamoDb = DynamoDbClient.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/api/trafik", ApiServer::handleApi);
        server.createContext("/",           ApiServer::handleDashboard);
        server.start();
        System.out.println("Dashboard acik: http://localhost:" + PORT);
        System.out.println("API siralama alani: timestamp");
    }

    private static void handleApi(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(405, -1);
            return;
        }

        try {
            List<Map<String, AttributeValue>> rows = dynamoDb
                    .scan(ScanRequest.builder().tableName(TABLE).build())
                    .items()
                    .stream()
                    .sorted(Comparator.comparing(
                            row -> firstAttr(row, "timestamp", "saat"),
                            Comparator.reverseOrder()))
                    .toList();

            JSONArray arr = new JSONArray();
            for (Map<String, AttributeValue> row : rows) {
                JSONObject obj = new JSONObject();
                obj.put("kavşak",      firstAttr(row, "kavşak", "kavÅŸak"));
                obj.put("araç_sayısı", firstAttr(row, "araç_sayısı", "araÃ§_sayÄ±sÄ±"));
                obj.put("yoğunluk",    firstAttr(row, "yoğunluk", "yoÄŸunluk"));
                obj.put("saat",        attr(row, "saat"));
                obj.put("timestamp",   attr(row, "timestamp"));
                arr.put(obj);
            }

            sendResponse(ex, 200, "application/json; charset=utf-8", arr.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            String err = new JSONObject().put("hata", e.getMessage()).toString();
            sendResponse(ex, 500, "application/json; charset=utf-8", err.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void handleDashboard(HttpExchange ex) throws IOException {
        File file = new File("dashboard.html");
        if (!file.exists()) {
            byte[] msg = "dashboard.html bulunamadi - proje klasorunde olmali".getBytes(StandardCharsets.UTF_8);
            sendResponse(ex, 404, "text/plain; charset=utf-8", msg);
            return;
        }

        byte[] bytes = Files.readAllBytes(file.toPath());
        sendResponse(ex, 200, "text/html; charset=utf-8", bytes);
    }

    private static void sendResponse(HttpExchange ex, int code, String contentType, byte[] body)
            throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    private static String attr(Map<String, AttributeValue> row, String key) {
        AttributeValue v = row.get(key);
        if (v == null) return "";
        return v.s() != null ? v.s() : (v.n() != null ? v.n() : "");
    }

    private static String firstAttr(Map<String, AttributeValue> row, String... keys) {
        for (String key : keys) {
            String value = attr(row, key);
            if (!value.isBlank()) return value;
        }
        return "";
    }
}
