package com.example.distributedsystem;

import com.example.distributedsystem.proto.HeartbeatRequest;
import com.example.distributedsystem.proto.JobAssignment;
import com.example.distributedsystem.proto.JobResult;
import com.example.distributedsystem.proto.JobServiceGrpc;
import com.example.distributedsystem.proto.WorkerRequest;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class WorkerClient {
    private static final Logger log = LoggerFactory.getLogger(WorkerClient.class);
    private final String workerId = UUID.randomUUID().toString();
    private final Config config;
    private final ManagedChannel channel;
    private final JobServiceGrpc.JobServiceBlockingStub stub;
    private final WorkSimulator simulator = new WorkSimulator();

    public WorkerClient(Config config) {
        this.config = config;
        this.channel = ManagedChannelBuilder
                .forAddress(config.masterHost(), config.masterPort())
                .usePlaintext()
                .build();
        this.stub = JobServiceGrpc.newBlockingStub(channel);
    }

    private void run() throws InterruptedException {
        log.info("Worker {} started. Master {}:{}", workerId, config.masterHost(), config.masterPort());
        ScheduledExecutorService heartbeatExec = Executors.newSingleThreadScheduledExecutor();
        heartbeatExec.scheduleAtFixedRate(this::sendHeartbeat, 0, 5, TimeUnit.SECONDS);

        try {
            while (true) {
                JobAssignment assignment = stub.fetchJob(WorkerRequest.newBuilder().setWorkerId(workerId).build());
                if (assignment.getJobId().isBlank()) {
                    Thread.sleep(1000);
                    continue;
                }
                log.info("Worker {} picked job {}", workerId, assignment.getJobId());
                WorkSimulator.Result result = simulator.run(assignment.getPayload());
                JobResult jobResult = JobResult.newBuilder()
                        .setJobId(assignment.getJobId())
                        .setWorkerId(workerId)
                        .setStatus(result.status().name())
                        .setLog(result.log())
                        .setStartedAtMs(result.startedAt())
                        .setFinishedAtMs(result.finishedAt())
                        .build();
                stub.reportResult(jobResult);
            }
        } catch (Exception e) {
            log.error("Worker loop failed", e);
        } finally {
            heartbeatExec.shutdown();
            channel.shutdownNow();
            channel.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private void sendHeartbeat() {
        try {
            stub.heartbeat(HeartbeatRequest.newBuilder()
                    .setWorkerId(workerId)
                    .setTsMs(System.currentTimeMillis())
                    .build());
        } catch (Exception e) {
            log.warn("Heartbeat failed: {}", e.getMessage());
        }
    }

    public static void main(String[] args) throws InterruptedException {
        Config config = Config.fromEnv();
        WorkerClient worker = new WorkerClient(config);
        worker.run();
    }
}
