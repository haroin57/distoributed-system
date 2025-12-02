package com.example.distributedsystem;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class MasterServer {
    private static final Logger log = LoggerFactory.getLogger(MasterServer.class);
    private Server server;
    private ScheduledExecutorService metricsExecutor;
    private RestApiServer restApiServer;

    private void start(Config config) throws IOException {
        JobRepository repository = new JobRepository(config.dbPath());
        repository.init();
        RedisQueueClient queueClient = new RedisQueueClient(config.redisHost(), config.redisPort());

        server = ServerBuilder.forPort(config.grpcPort())
                .addService(new JobServiceImpl(repository, queueClient, config.fetchTimeoutSeconds()))
                .build()
                .start();

        log.info("Master server started on port {}", config.grpcPort());

        restApiServer = new RestApiServer(config.apiPort(), repository, queueClient);
        restApiServer.start();

        metricsExecutor = Executors.newSingleThreadScheduledExecutor();
        metricsExecutor.scheduleAtFixedRate(() -> sampleMetrics(repository, queueClient), 5, config.metricsIntervalSeconds(), TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down gRPC server...");
            stop();
            log.info("Server shut down.");
        }));
    }

    private void sampleMetrics(JobRepository repository, RedisQueueClient queueClient) {
        long queueLength = queueClient.queueLength();
        long activeWorkers = queueClient.activeWorkers();
        Optional<Long> avgLatency = repository.averageLatencyMs();
        repository.recordMetric(queueLength, activeWorkers, avgLatency);
        log.debug("Metrics recorded: queueLength={}, activeWorkers={}, avgLatencyMs={}",
                queueLength, activeWorkers, avgLatency.orElse(null));
    }

    private void stop() {
        if (server != null) {
            server.shutdown();
        }
        if (restApiServer != null) {
            restApiServer.stop();
        }
        if (metricsExecutor != null) {
            metricsExecutor.shutdown();
        }
    }

    private void blockUntilShutdown() throws InterruptedException {
        if (server != null) {
            server.awaitTermination();
        }
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        Config config = Config.fromEnv();
        MasterServer masterServer = new MasterServer();
        masterServer.start(config);
        masterServer.blockUntilShutdown();
    }
}
