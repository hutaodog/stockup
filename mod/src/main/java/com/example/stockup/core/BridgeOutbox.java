package com.example.stockup.core;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 退避重试 + 内存队列（纯 Java，可注入 Sleeper 让测试不真等）。
 *
 * <p>口径（任务书 §2）：断线退避重试 3 次后进内存队列；恢复后**按序**补发。
 * 「3 次」= 最多 3 次尝试（1 次首发 + 2 次退避重试），第 3 次仍失败 → 入队。
 */
public final class BridgeOutbox {

    /** 默认策略：最多 3 次尝试，退避 500ms / 1000ms。 */
    public static RetryPolicy defaultPolicy() {
        return new RetryPolicy(3, List.of(Duration.ofMillis(500), Duration.ofMillis(1000)));
    }

    public record RetryPolicy(int maxAttempts, List<Duration> backoff) {
        public RetryPolicy {
            if (maxAttempts < 1) {
                throw new IllegalArgumentException("maxAttempts 必须 >= 1");
            }
            backoff = List.copyOf(backoff);
        }

        /** 第 n 次失败后（n 从 1 起）等待多久再试。 */
        public long delayMillisAfterAttempt(int attempt) {
            if (backoff.isEmpty()) {
                return 0L;
            }
            int idx = Math.min(attempt, backoff.size()) - 1;
            return backoff.get(Math.max(0, idx)).toMillis();
        }
    }

    /** 可注入的睡眠，测试里换成不睡的。 */
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public enum Outcome { SENT, QUEUED }

    /** 投递结果：发出去了 + 响应体，或者进了队列。 */
    public record Delivery(Outcome outcome, String body) {
        public boolean sent() {
            return outcome == Outcome.SENT;
        }
    }

    /** 事件回调（游戏里用来写日志/提示）。 */
    public interface Listener {
        default void onRetry(int attempt, BridgeClient.BridgeException error) {
        }

        default void onQueued(BridgeClient.OutboundCall call, BridgeClient.BridgeException error) {
        }

        default void onFlushed(BridgeClient.OutboundCall call) {
        }
    }

    private final BridgeClient client;
    private final RetryPolicy policy;
    private final Sleeper sleeper;
    private final Listener listener;
    private final Deque<BridgeClient.OutboundCall> queue = new ArrayDeque<>();

    private int lastAttempts;
    private BridgeClient.BridgeException lastError;

    public BridgeOutbox(BridgeClient client) {
        this(client, defaultPolicy(), Thread::sleep, new Listener() {
        });
    }

    public BridgeOutbox(BridgeClient client, RetryPolicy policy, Sleeper sleeper, Listener listener) {
        this.client = client;
        this.policy = policy;
        this.sleeper = sleeper;
        this.listener = listener == null ? new Listener() {
        } : listener;
    }

    /** 同步投递：最多 policy.maxAttempts() 次；仍失败则入队并返回 QUEUED。 */
    public synchronized Delivery submit(BridgeClient.OutboundCall call) {
        lastAttempts = 0;
        lastError = null;
        BridgeClient.BridgeException last = null;
        for (int attempt = 1; attempt <= policy.maxAttempts(); attempt++) {
            lastAttempts = attempt;
            try {
                String body = client.send(call);
                return new Delivery(Outcome.SENT, body);
            } catch (BridgeClient.BridgeException e) {
                last = e;
                lastError = e;
                if (attempt < policy.maxAttempts()) {
                    listener.onRetry(attempt, e);
                    sleep(policy.delayMillisAfterAttempt(attempt));
                }
            }
        }
        queue.addLast(call);
        listener.onQueued(call, last);
        return new Delivery(Outcome.QUEUED, null);
    }

    /** 恢复后按序补发；遇到第一个失败就停（保持顺序，下次再补）。返回补发成功的条数。 */
    public synchronized int flush() {
        int sent = 0;
        while (!queue.isEmpty()) {
            BridgeClient.OutboundCall call = queue.peekFirst();
            try {
                client.send(call);
            } catch (BridgeClient.BridgeException e) {
                lastError = e;
                break;
            }
            queue.pollFirst();
            sent++;
            listener.onFlushed(call);
        }
        return sent;
    }

    public synchronized int queuedCount() {
        return queue.size();
    }

    public synchronized List<BridgeClient.OutboundCall> pending() {
        return List.copyOf(new ArrayList<>(queue));
    }

    public synchronized int lastAttempts() {
        return lastAttempts;
    }

    public synchronized BridgeClient.BridgeException lastError() {
        return lastError;
    }

    public RetryPolicy policy() {
        return policy;
    }

    private void sleep(long millis) {
        if (millis <= 0L) {
            return;
        }
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
