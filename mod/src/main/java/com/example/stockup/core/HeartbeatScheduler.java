package com.example.stockup.core;

/**
 * 心跳节拍器（纯 Java）：每 5 秒一次 handshake + tasks。
 *
 * <p>不持有线程，只回答"现在该不该跑"，由调用方（MC 的 client tick 或测试）喂时间戳。
 */
public final class HeartbeatScheduler {

    /** 任务书 §2：每 5 秒一次。 */
    public static final long INTERVAL_MILLIS = 5000L;

    private long nextAtMillis = Long.MIN_VALUE;

    /** 是否到点（第一次调用恒为 true）。 */
    public boolean due(long nowMillis) {
        return nextAtMillis == Long.MIN_VALUE || nowMillis >= nextAtMillis;
    }

    /** 跑完一次后调用，排下一次。 */
    public void markRun(long nowMillis) {
        nextAtMillis = nowMillis + INTERVAL_MILLIS;
    }

    /** 强制下一次立刻到点（例如玩家手动刷新）。 */
    public void reset() {
        nextAtMillis = Long.MIN_VALUE;
    }

    public long nextAtMillis() {
        return nextAtMillis;
    }

    /** 距下次还有多久（毫秒），未排程返回 0。 */
    public long remainingMillis(long nowMillis) {
        if (nextAtMillis == Long.MIN_VALUE) {
            return 0L;
        }
        long r = nextAtMillis - nowMillis;
        return r > 0L ? r : 0L;
    }
}
