package com.agy.gateway.handlers;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Centralized, single-use approval manager for command execution requests.
 * Commands remain PENDING until explicitly approved or rejected via the native Android UI,
 * and automatically transition to EXPIRED if not approved before the deadline.
 */
public final class NativeExecApprovalManager {

    public enum Status {
        PENDING,
        APPROVED,
        REJECTED,
        RUNNING,
        COMPLETED,
        FAILED,
        EXPIRED
    }

    public interface ExecutionRunner {
        void execute(ExecRequest request);
    }

    public static final long DEFAULT_EXPIRY_MS = 120_000L;

    private static final NativeExecApprovalManager INSTANCE = new NativeExecApprovalManager();

    private final ConcurrentHashMap<String, ExecRequest> requests = new ConcurrentHashMap<>();
    private final ExecutorService execPool = Executors.newCachedThreadPool();
    private final ScheduledExecutorService expiryScheduler = Executors.newSingleThreadScheduledExecutor();
    private volatile long expiryMs = DEFAULT_EXPIRY_MS;

    private NativeExecApprovalManager() {
        expiryScheduler.scheduleAtFixedRate(this::expireStaleRequests, 5, 5, TimeUnit.SECONDS);
    }

    public static NativeExecApprovalManager getInstance() {
        return INSTANCE;
    }

    public void setExpiryMsForTesting(long expiryMs) {
        this.expiryMs = Math.max(50L, expiryMs);
    }

    public void resetForTesting() {
        requests.clear();
        this.expiryMs = DEFAULT_EXPIRY_MS;
    }

    public ExecRequest registerRequest(String cmd, String cwd, boolean useRish, String source, long timeoutMs) {
        expireStaleRequests();
        long now = System.currentTimeMillis();
        String requestId = "req_" + now + "_" + UUID.randomUUID().toString().substring(0, 8);
        ExecRequest req = new ExecRequest(requestId, cmd, cwd, useRish, source, timeoutMs, now, now + expiryMs);
        requests.put(requestId, req);
        return req;
    }

    public ExecRequest getRequest(String requestId) {
        if (requestId == null || requestId.isEmpty()) {
            return null;
        }
        ExecRequest req = requests.get(requestId);
        if (req != null) {
            req.checkExpiry(System.currentTimeMillis());
        }
        return req;
    }

    /**
     * Explicitly approves a PENDING request and executes it exactly once.
     * Must only be called from the native Android approval UI.
     */
    public boolean approveAndExecute(String requestId, ExecutionRunner runner) {
        ExecRequest req = getRequest(requestId);
        if (req == null || runner == null) {
            return false;
        }
        synchronized (req) {
            req.checkExpiry(System.currentTimeMillis());
            if (req.status != Status.PENDING || req.consumed) {
                return false;
            }
            req.status = Status.APPROVED;
            req.consumed = true;
        }
        execPool.submit(() -> {
            synchronized (req) {
                if (req.status != Status.APPROVED) {
                    return;
                }
                req.status = Status.RUNNING;
            }
            runner.execute(req);
        });
        return true;
    }

    /**
     * Explicitly rejects a PENDING request.
     * Must only be called from the native Android approval UI.
     */
    public boolean reject(String requestId) {
        ExecRequest req = getRequest(requestId);
        if (req == null) {
            return false;
        }
        synchronized (req) {
            req.checkExpiry(System.currentTimeMillis());
            if (req.status != Status.PENDING) {
                return false;
            }
            req.status = Status.REJECTED;
            req.consumed = true;
            return true;
        }
    }

    public void expireStaleRequests() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, ExecRequest> entry : requests.entrySet()) {
            ExecRequest req = entry.getValue();
            req.checkExpiry(now);
        }
    }

    /**
     * Returns all currently PENDING requests (excluding expired ones), ordered oldest first.
     */
    public List<ExecRequest> getPendingRequests() {
        expireStaleRequests();
        List<ExecRequest> pending = new ArrayList<>();
        for (ExecRequest req : requests.values()) {
            if (req.getStatus() == Status.PENDING) {
                pending.add(req);
            }
        }
        pending.sort(Comparator.comparingLong(r -> r.createdAtMs));
        return pending;
    }

    public JSONObject toStatusJson(String requestId) {
        JSONObject resp = new JSONObject();
        try {
            ExecRequest req = getRequest(requestId);
            if (req == null) {
                resp.put("ok", false);
                resp.put("error", "unknown request_id");
                return resp;
            }
            synchronized (req) {
                resp.put("ok", true);
                resp.put("request_id", req.requestId);
                resp.put("status", req.status.name());
                resp.put("cmd", req.cmd);
                resp.put("cwd", req.cwd);
                resp.put("method", req.useRish ? "rish" : "shell");
                resp.put("created_at_ms", req.createdAtMs);
                resp.put("expires_at_ms", req.expiresAtMs);
                if (req.status == Status.COMPLETED || req.status == Status.FAILED) {
                    resp.put("exit_code", req.exitCode);
                    resp.put("stdout", req.stdout != null ? req.stdout : "");
                    resp.put("stderr", req.stderr != null ? req.stderr : "");
                    resp.put("duration_ms", req.durationMs);
                    if (req.error != null) {
                        resp.put("error", req.error);
                    }
                } else if (req.status == Status.REJECTED) {
                    resp.put("error", "command rejected by user");
                } else if (req.status == Status.EXPIRED) {
                    resp.put("error", "approval request expired");
                }
            }
        } catch (Exception ignored) {
        }
        return resp;
    }

    public static final class ExecRequest {
        public final String requestId;
        public final String cmd;
        public final String cwd;
        public final boolean useRish;
        public final String source;
        public final long timeoutMs;
        public final long createdAtMs;
        public final long expiresAtMs;

        Status status = Status.PENDING;
        boolean consumed = false;
        int exitCode = -1;
        String stdout = "";
        String stderr = "";
        long durationMs = 0L;
        String error = null;

        ExecRequest(String requestId, String cmd, String cwd, boolean useRish,
                    String source, long timeoutMs, long createdAtMs, long expiresAtMs) {
            this.requestId = requestId;
            this.cmd = cmd;
            this.cwd = cwd;
            this.useRish = useRish;
            this.source = source;
            this.timeoutMs = timeoutMs;
            this.createdAtMs = createdAtMs;
            this.expiresAtMs = expiresAtMs;
        }

        public synchronized Status getStatus() {
            checkExpiry(System.currentTimeMillis());
            return status;
        }

        synchronized void checkExpiry(long nowMs) {
            if (status == Status.PENDING && nowMs >= expiresAtMs) {
                status = Status.EXPIRED;
                consumed = true;
            }
        }

        public synchronized void markCompleted(int exitCode, String stdout, String stderr, long durationMs) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.durationMs = durationMs;
            this.status = (exitCode == 0) ? Status.COMPLETED : Status.FAILED;
        }

        public synchronized void markFailed(int exitCode, String stdout, String stderr, long durationMs, String error) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.durationMs = durationMs;
            this.error = error;
            this.status = Status.FAILED;
        }
    }
}
