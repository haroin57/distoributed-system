package com.example.distributedsystem;

import com.example.distributedsystem.proto.HeartbeatAck;
import com.example.distributedsystem.proto.HeartbeatRequest;
import com.example.distributedsystem.proto.JobAssignment;
import com.example.distributedsystem.proto.JobRequest;
import com.example.distributedsystem.proto.JobResponse;
import com.example.distributedsystem.proto.JobResult;
import com.example.distributedsystem.proto.JobServiceGrpc;
import com.example.distributedsystem.proto.ReportAck;
import com.example.distributedsystem.proto.WorkerRequest;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;

public class JobServiceImpl extends JobServiceGrpc.JobServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(JobServiceImpl.class);
    private final JobRepository repository;
    private final RedisQueueClient queueClient;
    private final int fetchTimeoutSeconds;

    public JobServiceImpl(JobRepository repository, RedisQueueClient queueClient, int fetchTimeoutSeconds) {
        this.repository = repository;
        this.queueClient = queueClient;
        this.fetchTimeoutSeconds = fetchTimeoutSeconds;
    }

    @Override
    public void submitJob(JobRequest request, StreamObserver<JobResponse> responseObserver) {
        String jobId = UUID.randomUUID().toString();
        repository.insertJob(jobId, request.getPayload());
        queueClient.enqueueJob(jobId);
        log.info("Enqueued job {}", jobId);
        responseObserver.onNext(JobResponse.newBuilder().setJobId(jobId).build());
        responseObserver.onCompleted();
    }

    @Override
    public void fetchJob(WorkerRequest request, StreamObserver<JobAssignment> responseObserver) {
        Optional<String> jobIdOpt = queueClient.popJobBlocking(fetchTimeoutSeconds);
        if (jobIdOpt.isEmpty()) {
            responseObserver.onNext(JobAssignment.newBuilder().build());
            responseObserver.onCompleted();
            return;
        }

        String jobId = jobIdOpt.get();
        Optional<String> payloadOpt = repository.payloadFor(jobId);
        if (payloadOpt.isEmpty()) {
            log.warn("Payload missing for job {}, returning to queue", jobId);
            queueClient.returnJob(jobId);
            responseObserver.onNext(JobAssignment.newBuilder().build());
            responseObserver.onCompleted();
            return;
        }

        long now = System.currentTimeMillis();
        repository.markRunning(jobId, request.getWorkerId(), now);
        log.info("Assigned job {} to worker {}", jobId, request.getWorkerId());
        responseObserver.onNext(
                JobAssignment.newBuilder()
                        .setJobId(jobId)
                        .setPayload(payloadOpt.get())
                        .build()
        );
        responseObserver.onCompleted();
    }

    @Override
    public void reportResult(JobResult request, StreamObserver<ReportAck> responseObserver) {
        JobStatus status = JobStatus.fromString(request.getStatus());
        long started = request.getStartedAtMs() == 0 ? System.currentTimeMillis() : request.getStartedAtMs();
        long finished = request.getFinishedAtMs() == 0 ? System.currentTimeMillis() : request.getFinishedAtMs();

        repository.markResult(request.getJobId(), request.getWorkerId(), status, request.getLog(), started, finished);
        queueClient.ackJob(request.getJobId());
        log.info("Job {} completed with status {} by worker {}", request.getJobId(), status, request.getWorkerId());
        responseObserver.onNext(ReportAck.newBuilder().build());
        responseObserver.onCompleted();
    }

    @Override
    public void heartbeat(HeartbeatRequest request, StreamObserver<HeartbeatAck> responseObserver) {
        queueClient.heartbeat(request.getWorkerId(), request.getTsMs());
        responseObserver.onNext(HeartbeatAck.newBuilder().build());
        responseObserver.onCompleted();
    }
}
