package com.example.distributedsystem;

public record JobRecord(
        String id,
        String payload,
        String status,
        String workerId,
        Long enqueuedAt,
        Long startedAt,
        Long finishedAt,
        String log
) {
}
