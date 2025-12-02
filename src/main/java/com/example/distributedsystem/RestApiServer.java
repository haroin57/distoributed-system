package com.example.distributedsystem;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class RestApiServer {
    private static final Logger log = LoggerFactory.getLogger(RestApiServer.class);
    private final HttpServer server;
    private final ObjectMapper mapper = new ObjectMapper();
    private final JobRepository repository;
    private final RedisQueueClient queueClient;

    public RestApiServer(int port, JobRepository repository, RedisQueueClient queueClient) throws IOException {
        this.repository = repository;
        this.queueClient = queueClient;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/jobs", new JobsHandler());
        server.createContext("/api/overview", new OverviewHandler());
    }

    public void start() {
        server.start();
        log.info("REST API server started on port {}", server.getAddress().getPort());
    }

    public void stop() {
        server.stop(0);
    }

    private abstract class BaseHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                addCors(exchange);
                if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(200, -1);
                    return;
                }
                doHandle(exchange);
            } catch (Exception e) {
                log.error("API handler error", e);
                writeJson(exchange, 500, Map.of("error", "internal_error"));
            } finally {
                exchange.close();
            }
        }

        protected abstract void doHandle(HttpExchange exchange) throws IOException;
    }

    private class JobsHandler extends BaseHandler {
        @Override
        protected void doHandle(HttpExchange exchange) throws IOException {
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                handleList(exchange);
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                handleSubmit(exchange);
            } else {
                exchange.sendResponseHeaders(405, -1);
            }
        }

        private void handleList(HttpExchange exchange) throws IOException {
            int limit = 50;
            String query = exchange.getRequestURI().getQuery();
            if (query != null) {
                for (String part : query.split("&")) {
                    String[] kv = part.split("=");
                    if (kv.length == 2 && "limit".equalsIgnoreCase(kv[0])) {
                        try {
                            limit = Math.max(1, Integer.parseInt(kv[1]));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            List<JobRecord> jobs = repository.listRecentJobs(limit);
            writeJson(exchange, 200, Map.of("items", jobs));
        }

        private void handleSubmit(HttpExchange exchange) throws IOException {
            Map<String, Object> body = readJson(exchange.getRequestBody());
            String payload = body.getOrDefault("payload", "").toString();
            if (payload.isBlank()) {
                writeJson(exchange, 400, Map.of("error", "payload_required"));
                return;
            }
            String jobId = UUID.randomUUID().toString();
            repository.insertJob(jobId, payload);
            queueClient.enqueueJob(jobId);
            writeJson(exchange, 200, Map.of("job_id", jobId));
        }
    }

    private class OverviewHandler extends BaseHandler {
        @Override
        protected void doHandle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            long queueLength = queueClient.queueLength();
            long activeWorkers = queueClient.activeWorkers();
            Optional<Long> avgLatency = repository.averageLatencyMs();
            Map<String, Object> resp = new HashMap<>();
            resp.put("queue_length", queueLength);
            resp.put("active_workers", activeWorkers);
            resp.put("avg_latency_ms", avgLatency.orElse(null));
            writeJson(exchange, 200, resp);
        }
    }

    private Map<String, Object> readJson(InputStream is) throws IOException {
        if (is == null) {
            return Map.of();
        }
        return mapper.readValue(is, Map.class);
    }

    private void writeJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(body);
        Headers headers = exchange.getResponseHeaders();
        headers.add("Content-Type", "application/json; charset=utf-8");
        addCors(exchange);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void addCors(HttpExchange exchange) {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type");
    }
}
