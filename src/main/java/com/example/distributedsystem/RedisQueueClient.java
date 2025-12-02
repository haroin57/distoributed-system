package com.example.distributedsystem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.ScanParams;
import redis.clients.jedis.ScanResult;

import java.io.Closeable;
import java.io.IOException;
import java.util.Optional;

public class RedisQueueClient implements Closeable {
    private static final Logger log = LoggerFactory.getLogger(RedisQueueClient.class);
    private static final String JOB_QUEUE = "job_queue";
    private static final String PROCESSING_QUEUE = "processing_queue";
    private static final String WORKER_PREFIX = "worker:";
    private static final int HEARTBEAT_TTL_SECONDS = 15;

    private final JedisPool pool;

    public RedisQueueClient(String host, int port) {
        this.pool = new JedisPool(host, port);
    }

    public void enqueueJob(String jobId) {
        try (Jedis jedis = pool.getResource()) {
            jedis.lpush(JOB_QUEUE, jobId);
        }
    }

    public Optional<String> popJobBlocking(int timeoutSeconds) {
        try (Jedis jedis = pool.getResource()) {
            String jobId = jedis.brpoplpush(JOB_QUEUE, PROCESSING_QUEUE, timeoutSeconds);
            return Optional.ofNullable(jobId);
        }
    }

    public void ackJob(String jobId) {
        try (Jedis jedis = pool.getResource()) {
            jedis.lrem(PROCESSING_QUEUE, 0, jobId);
        }
    }

    public void returnJob(String jobId) {
        try (Jedis jedis = pool.getResource()) {
            jedis.lrem(PROCESSING_QUEUE, 0, jobId);
            jedis.lpush(JOB_QUEUE, jobId);
        }
    }

    public void heartbeat(String workerId, long tsMs) {
        try (Jedis jedis = pool.getResource()) {
            jedis.setex(WORKER_PREFIX + workerId, HEARTBEAT_TTL_SECONDS, String.valueOf(tsMs));
        }
    }

    public long queueLength() {
        try (Jedis jedis = pool.getResource()) {
            return jedis.llen(JOB_QUEUE);
        }
    }

    public long activeWorkers() {
        try (Jedis jedis = pool.getResource()) {
            long count = 0;
            String cursor = ScanParams.SCAN_POINTER_START;
            ScanParams params = new ScanParams().match(WORKER_PREFIX + "*").count(100);
            do {
                ScanResult<String> scanResult = jedis.scan(cursor, params);
                count += scanResult.getResult().size();
                cursor = scanResult.getCursor();
            } while (!"0".equals(cursor));
            return count;
        }
    }

    @Override
    public void close() throws IOException {
        pool.close();
    }
}
