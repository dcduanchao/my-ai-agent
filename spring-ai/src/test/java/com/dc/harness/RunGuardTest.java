package com.dc.harness;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.DefaultUsage;
import static org.junit.jupiter.api.Assertions.*;

class RunGuardTest {
    @Test
    void roundBudget() {
        RunGuard guard = new RunGuard(2, 100, Duration.ofSeconds(1));
        assertTrue(guard.tryStartModelRound());
        assertTrue(guard.tryStartModelRound());
        assertFalse(guard.tryStartModelRound());
    }

    @Test
    void reportedTokenBudget() {
        RunGuard guard = new RunGuard(4, 100, Duration.ofMinutes(1));
        assertTrue(guard.tryStartModelRound());
        guard.recordUsage(new DefaultUsage(80, 20));
        assertTrue(guard.tokenLimitReached());
        assertFalse(guard.tryStartModelRound());
    }

    @Test
    void deadlineWithoutSleep() {
        AtomicLong now = new AtomicLong();
        RunGuard guard = new RunGuard(4, 100, Duration.ofSeconds(1), now::get);
        now.set(Duration.ofSeconds(1).toNanos());
        assertTrue(guard.expired());
        assertFalse(guard.tryStartModelRound());
    }
}
