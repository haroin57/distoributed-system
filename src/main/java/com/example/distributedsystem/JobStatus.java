package com.example.distributedsystem;

public enum JobStatus {
    QUEUED,
    RUNNING,
    SUCCESS,
    FAILURE;

    public static String asString(JobStatus status) {
        return status.name();
    }

    public static JobStatus fromString(String value) {
        try {
            return JobStatus.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException | NullPointerException ex) {
            return FAILURE;
        }
    }
}
