package com.example.distributedsystem;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class JobRepository {
    private static final Logger log = LoggerFactory.getLogger(JobRepository.class);
    private final String dbUrl;

    public JobRepository(String dbPath) {
        File dbFile = new File(dbPath);
        if (dbFile.getParentFile() != null) {
            dbFile.getParentFile().mkdirs();
        }
        this.dbUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
    }

    public void init() {
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA journal_mode=WAL;");
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS jobs (
                        id TEXT PRIMARY KEY,
                        payload TEXT NOT NULL,
                        status TEXT NOT NULL,
                        worker_id TEXT,
                        enqueued_at INTEGER,
                        started_at INTEGER,
                        finished_at INTEGER,
                        log TEXT
                    )
                    """);
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS metrics (
                        ts INTEGER,
                        queue_length INTEGER,
                        active_workers INTEGER,
                        avg_latency_ms INTEGER
                    )
                    """);
        } catch (SQLException e) {
            log.error("Failed to initialize database", e);
        }
    }

    public void insertJob(String jobId, String payload) {
        String sql = "INSERT INTO jobs (id, payload, status, enqueued_at) VALUES (?, ?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, jobId);
            ps.setString(2, payload);
            ps.setString(3, JobStatus.asString(JobStatus.QUEUED));
            ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            log.error("Failed to insert job {}", jobId, e);
        }
    }

    public Optional<String> payloadFor(String jobId) {
        String sql = "SELECT payload FROM jobs WHERE id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, jobId);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return Optional.ofNullable(rs.getString("payload"));
            }
        } catch (SQLException e) {
            log.error("Failed to fetch payload for {}", jobId, e);
        }
        return Optional.empty();
    }

    public void markRunning(String jobId, String workerId, long startedAtMs) {
        String sql = "UPDATE jobs SET status = ?, worker_id = ?, started_at = ? WHERE id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, JobStatus.asString(JobStatus.RUNNING));
            ps.setString(2, workerId);
            ps.setLong(3, startedAtMs);
            ps.setString(4, jobId);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.error("Failed to mark job {} as RUNNING", jobId, e);
        }
    }

    public void markResult(String jobId, String workerId, JobStatus status, String logMsg, long startedAtMs, long finishedAtMs) {
        String sql = "UPDATE jobs SET status = ?, worker_id = ?, started_at = ?, finished_at = ?, log = ? WHERE id = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, JobStatus.asString(status));
            ps.setString(2, workerId);
            ps.setLong(3, startedAtMs);
            ps.setLong(4, finishedAtMs);
            ps.setString(5, logMsg);
            ps.setString(6, jobId);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.error("Failed to mark result for job {}", jobId, e);
        }
    }

    public Optional<Long> averageLatencyMs() {
        String sql = "SELECT AVG(finished_at - started_at) AS avg_latency FROM jobs WHERE finished_at IS NOT NULL AND started_at IS NOT NULL";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                long latency = rs.getLong("avg_latency");
                if (!rs.wasNull()) {
                    return Optional.of(latency);
                }
            }
        } catch (SQLException e) {
            log.error("Failed to compute average latency", e);
        }
        return Optional.empty();
    }

    public void recordMetric(long queueLength, long activeWorkers, Optional<Long> avgLatencyMs) {
        String sql = "INSERT INTO metrics (ts, queue_length, active_workers, avg_latency_ms) VALUES (?, ?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setLong(2, queueLength);
            ps.setLong(3, activeWorkers);
            if (avgLatencyMs.isPresent()) {
                ps.setLong(4, avgLatencyMs.get());
            } else {
                ps.setNull(4, java.sql.Types.INTEGER);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            log.error("Failed to record metrics", e);
        }
    }

    public List<JobRecord> listRecentJobs(int limit) {
        String sql = """
                SELECT id, payload, status, worker_id, enqueued_at, started_at, finished_at, log
                FROM jobs
                ORDER BY enqueued_at DESC
                LIMIT ?
                """;
        List<JobRecord> jobs = new ArrayList<>();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, limit));
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                jobs.add(new JobRecord(
                        rs.getString("id"),
                        rs.getString("payload"),
                        rs.getString("status"),
                        rs.getString("worker_id"),
                        getNullableLong(rs, "enqueued_at"),
                        getNullableLong(rs, "started_at"),
                        getNullableLong(rs, "finished_at"),
                        rs.getString("log")
                ));
            }
        } catch (SQLException e) {
            log.error("Failed to list recent jobs", e);
        }
        return jobs;
    }

    private Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(dbUrl);
    }
}
