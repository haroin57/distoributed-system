package com.example.distributedsystem;

import com.example.distributedsystem.proto.JobRequest;
import com.example.distributedsystem.proto.JobResponse;
import com.example.distributedsystem.proto.JobServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SubmitJobClient {
    private static final Logger log = LoggerFactory.getLogger(SubmitJobClient.class);

    public static void main(String[] args) {
        String payload = args.length > 0 ? String.join(" ", args) : "demo-payload";
        Config config = Config.fromEnv();
        ManagedChannel channel = ManagedChannelBuilder
                .forAddress(config.masterHost(), config.masterPort())
                .usePlaintext()
                .build();
        try {
            JobServiceGrpc.JobServiceBlockingStub stub = JobServiceGrpc.newBlockingStub(channel);
            JobResponse response = stub.submitJob(JobRequest.newBuilder().setPayload(payload).build());
            log.info("Submitted job {} payload='{}'", response.getJobId(), payload);
        } finally {
            channel.shutdownNow();
        }
    }
}
