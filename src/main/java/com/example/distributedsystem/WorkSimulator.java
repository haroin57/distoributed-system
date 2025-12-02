package com.example.distributedsystem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Random;

public class WorkSimulator {
    private static final Logger log = LoggerFactory.getLogger(WorkSimulator.class);
    private final Random random = new Random();

    public Result run(String payload) {
        long started = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        JobStatus status = JobStatus.SUCCESS;

        try {
            for (int step = 1; step <= 3; step++) {
                double value = spinCpu(payload, step);
                sb.append("step ").append(step).append(" checksum=").append(value).append("\n");
            }
        } catch (Exception e) {
            status = JobStatus.FAILURE;
            sb.append("error: ").append(e.getMessage());
            log.error("Work simulation failed", e);
        }

        long finished = System.currentTimeMillis();
        return new Result(status, sb.toString(), started, finished);
    }

    private double spinCpu(String payload, int step) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        int loops = 250_000;
        double acc = 0;
        for (int i = 0; i < loops; i++) {
            byte[] bytes = (payload + ":" + step + ":" + i + ":" + random.nextInt()).getBytes(StandardCharsets.UTF_8);
            byte[] hash = digest.digest(bytes);
            acc += (hash[0] & 0xFF) * 0.0001;
        }
        return acc;
    }

    public record Result(JobStatus status, String log, long startedAt, long finishedAt) {
    }
}
