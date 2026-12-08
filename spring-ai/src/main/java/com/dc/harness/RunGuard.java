package com.dc.harness;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.springframework.ai.chat.metadata.Usage;

/** 单任务、单线程使用。时间预算在步骤边界检查，不会中断正在执行的 I/O。 */
public final class RunGuard {
    private final int maxRounds;
    private final long maxReportedTokens;
    private final LongSupplier nanoTime;
    private final long start;
    private final long durationNanos;
    private int rounds;
    private long reportedTokens;

    public RunGuard(int maxRounds, long maxReportedTokens, Duration timeout) {
        this(maxRounds, maxReportedTokens, timeout, System::nanoTime);
    }

    RunGuard(int maxRounds, long maxReportedTokens, Duration timeout, LongSupplier nanoTime) {
        if (maxRounds < 1 || maxReportedTokens < 1 || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Positive budgets required");
        }
        this.maxRounds = maxRounds;
        this.maxReportedTokens = maxReportedTokens;
        this.nanoTime = Objects.requireNonNull(nanoTime);
        this.start = nanoTime.getAsLong();
        this.durationNanos = timeout.toNanos();
    }

    public boolean expired() { return nanoTime.getAsLong() - start >= durationNanos; }
    public boolean tokenLimitReached() { return reportedTokens >= maxReportedTokens; }
    public boolean canStartAnotherRound() { return rounds < maxRounds; }
    public boolean tryStartModelRound() {
        if (expired() || tokenLimitReached() || !canStartAnotherRound()) return false;
        rounds++;
        return true;
    }

    public void recordUsage(Usage usage) {
        if (usage == null || usage.getTotalTokens() == null) return;
        reportedTokens += Math.max(0, usage.getTotalTokens());
    }

    public int rounds() { return rounds; }
    public long reportedTokens() { return reportedTokens; }
}
