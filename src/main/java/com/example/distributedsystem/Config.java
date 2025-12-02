package com.example.distributedsystem;

import java.util.Optional;

public final class Config {
    private final String redisHost;
    private final int redisPort;
    private final String dbPath;
    private final int grpcPort;
    private final String masterHost;
    private final int masterPort;
    private final int fetchTimeoutSeconds;
    private final int metricsIntervalSeconds;
    private final int apiPort;

    private Config(
            String redisHost,
            int redisPort,
            String dbPath,
            int grpcPort,
            String masterHost,
            int masterPort,
            int fetchTimeoutSeconds,
            int metricsIntervalSeconds,
            int apiPort
    ) {
        this.redisHost = redisHost;
        this.redisPort = redisPort;
        this.dbPath = dbPath;
        this.grpcPort = grpcPort;
        this.masterHost = masterHost;
        this.masterPort = masterPort;
        this.fetchTimeoutSeconds = fetchTimeoutSeconds;
        this.metricsIntervalSeconds = metricsIntervalSeconds;
        this.apiPort = apiPort;
    }

    public static Config fromEnv() {
        String redisHost = envOrDefault("REDIS_HOST", "localhost");
        int redisPort = intEnv("REDIS_PORT", 6379);
        String dbPath = envOrDefault("DB_PATH", "data/jobs.db");
        int grpcPort = intEnv("GRPC_PORT", 50051);
        String masterHost = envOrDefault("MASTER_HOST", "localhost");
        int masterPort = intEnv("MASTER_PORT", grpcPort);
        int fetchTimeoutSeconds = intEnv("FETCH_TIMEOUT_SECONDS", 5);
        int metricsIntervalSeconds = intEnv("METRICS_INTERVAL_SECONDS", 10);
        int apiPort = intEnv("API_PORT", 8080);
        return new Config(redisHost, redisPort, dbPath, grpcPort, masterHost, masterPort, fetchTimeoutSeconds, metricsIntervalSeconds, apiPort);
    }

    private static String envOrDefault(String key, String defaultValue) {
        return Optional.ofNullable(System.getenv(key)).filter(v -> !v.isBlank()).orElse(defaultValue);
    }

    private static int intEnv(String key, int defaultValue) {
        try {
            return Integer.parseInt(envOrDefault(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public String redisHost() {
        return redisHost;
    }

    public int redisPort() {
        return redisPort;
    }

    public String dbPath() {
        return dbPath;
    }

    public int grpcPort() {
        return grpcPort;
    }

    public String masterHost() {
        return masterHost;
    }

    public int masterPort() {
        return masterPort;
    }

    public int fetchTimeoutSeconds() {
        return fetchTimeoutSeconds;
    }

    public int metricsIntervalSeconds() {
        return metricsIntervalSeconds;
    }

    public int apiPort() {
        return apiPort;
    }
}
