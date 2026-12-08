package com.dc.harness;

import java.time.Duration;
import java.util.UUID;
import com.dc.agent.AgentRuntime;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/** Facade：每个任务有独立预算，只向外暴露摘要，不返回原始消息历史。 */
public final class AgentHarness {
    public record Summary(String runId, AgentRuntime.Status status, String answer,
                          int rounds, long reportedTokens, long elapsedMillis) {}
    private final AgentRuntime runtime;
    private final ObservationRegistry registry;

    public AgentHarness(AgentRuntime runtime, ObservationRegistry registry) {
        this.runtime = runtime;
        this.registry = registry;
    }

    public Summary run(String question) {
        String id = UUID.randomUUID().toString();
        long start = System.nanoTime();
        Observation observation = Observation.start("learning.agent.run", registry);
        try (Observation.Scope scope = observation.openScope()) {
            AgentRuntime.Result result = runtime.run(question, new RunGuard(4, 4000, Duration.ofSeconds(30)));
            observation.lowCardinalityKeyValue("status", result.status().name());
            return new Summary(id, result.status(), result.answer(), result.rounds(),
                    result.reportedTokens(), Duration.ofNanos(System.nanoTime() - start).toMillis());
        }
        catch (RuntimeException ex) {
            observation.error(ex);
            throw ex;
        }
        finally {
            observation.stop();
        }
    }
}
