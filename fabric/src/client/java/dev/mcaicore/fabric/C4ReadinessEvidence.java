package dev.mcaicore.fabric;

import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.GuardPlan;
import dev.mcaicore.StatusSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;

/** Records existing samples only. It neither reads the world nor participates in a control decision. */
final class C4ReadinessEvidence {
    enum Stage { OBSERVED, REFRESHED, UNMEASURED }

    record Sample(Stage stage, long stampNs, C4InputReadiness local,
                  boolean playerPresent, boolean worldPresent, CoreEngine.WorldTick world,
                  StatusSnapshot status, CoreEngine.GuardMode guardMode, GuardPlan evaluatedGuardPlan, boolean c4) {
        long tick() { return local.clientTick(); }
        Boolean effective() { return world == null ? null : status.inputReady(); }
    }

    record Change(String input, Object before, Object after) { }
    record Edge(Sample before, Sample after, List<Change> changedInputs, List<String> failedInputs) {
        String id() {
            return after.status().sessionId() + "/" + after.tick() + "/" + after.stage();
        }

        boolean matches(StatusSnapshot terminal, CoreEngine.Token token) {
            var origin = after.status();
            return terminal.lastTaskId() != null && terminal.lastTaskId().equals(origin.activeTaskId())
                    && token.controlEpoch() == origin.controlEpoch()
                    && Objects.equals(terminal.sessionId(), origin.sessionId());
        }
    }

    private Sample last;
    private Edge edge;
    private Edge pendingEdge;
    private Sample pendingGap;

    void observe(Sample sample) {
        var prior = last;
        last = sample;
        boolean measured = sample.effective() != null;
        boolean contiguous = prior != null
                && sample.tick() >= prior.tick()
                && sample.tick() - prior.tick() <= 1
                && Objects.equals(prior.status().sessionId(), sample.status().sessionId());
        if (!measured) {
            edge = null;
            if (sample.c4() && (!contiguous || prior.effective() != null)) pendingGap = sample;
            return;
        }
        if (!contiguous || sample.effective() || !sameTask(prior.status(), sample.status())) edge = null;
        if (edge != null && !blockingInputs(sample).equals(edge.failedInputs())) edge = null;
        if (sample.c4() && contiguous && Boolean.TRUE.equals(prior.effective()) && !sample.effective()) {
            var changed = changes(prior, sample);
            var failed = blockingInputs(sample);
            edge = new Edge(prior, sample, changed,
                    failed.stream().filter(input -> changed.stream().anyMatch(change -> input.equals(change.input()))).toList());
            if (pendingEdge == null) pendingEdge = edge;
        }
    }

    void flush(Logger log) {
        var transition = pendingEdge;
        var gap = pendingGap;
        pendingEdge = null;
        pendingGap = null;
        if (transition != null) {
            log.info("MCAICORE C4 readiness_edge edgeId={} clientTick={} monotonicNs={} previous=true current=false "
                            + "evidence={} changedInputs={} failedInputs={} before={} after={}",
                    transition.id(), transition.after().tick(), transition.after().stampNs(),
                    transition.failedInputs().isEmpty() ? "PREDICATE_FELL_WITHOUT_CHANGED_INPUT" : "INPUT_CHANGE_OBSERVED",
                    transition.changedInputs(), transition.failedInputs(), transition.before(), transition.after());
        }
        if (gap != null) {
            log.info("MCAICORE C4 readiness_gap reason=NO_ENGINE_SAMPLE clientTick={} monotonicNs={} observed={}",
                    gap.tick(), gap.stampNs(), gap);
        }
    }

    void terminal(Logger log, long tick, StatusSnapshot terminal, CoreEngine.Token token, boolean sequence) {
        if (!"CONTROL_UNAVAILABLE".equals(terminal.lastTaskReason())) return;
        flush(log);
        String match = link(tick, terminal, token, sequence);
        log.info("MCAICORE C4 readiness_terminal reason=CONTROL_UNAVAILABLE link={} edgeId={} clientTick={} "
                        + "monotonicNs={} path={} session={} taskId={} preEpoch={} postEpoch={} outcome={} "
                        + "postOwner={} postActiveTask={} postLease={} decisionSample={}",
                match, "EDGE_LINKED".equals(match) ? edge.id() : null, tick, System.nanoTime(),
                sequence ? "SEQUENCE" : "LOCAL_MISSION", terminal.sessionId(), terminal.lastTaskId(),
                token.controlEpoch(), terminal.controlEpoch(), terminal.lastTaskOutcome(),
                terminal.owner(), terminal.activeTaskId(), terminal.leaseExpiresInTicks(), last);
    }

    String link(long tick, StatusSnapshot terminal, CoreEngine.Token token, boolean sequence) {
        var sample = last;
        if (sample == null || sample.tick() != tick || sample.stage() != Stage.REFRESHED) return "UNMEASURED";
        var before = sample.status();
        if (terminal.lastTaskId() == null || !terminal.lastTaskId().equals(before.activeTaskId())
                || token.controlEpoch() != before.controlEpoch()
                || !Objects.equals(terminal.sessionId(), before.sessionId())) return "TASK_CONTEXT_CHANGED";
        if (before.inputReady()) return "OTHER_PREDICATE";
        if (before.paused() || before.owner() != ControlOwner.AGENT || before.leaseExpiresInTicks() == null
                || before.leaseExpiresInTicks() <= 0
                || (!sequence && (before.threatPresent() || before.manualMovementActive()))) {
            return "COMPETING_GATE";
        }
        return edge != null && edge.matches(terminal, token) && !edge.failedInputs().isEmpty()
                ? "EDGE_LINKED" : "NO_RECORDED_EDGE";
    }

    private static boolean sameTask(StatusSnapshot a, StatusSnapshot b) {
        return a.controlEpoch() == b.controlEpoch() && Objects.equals(a.activeTaskId(), b.activeTaskId());
    }

    private static List<String> blockingInputs(Sample sample) {
        var world = sample.world();
        var local = sample.local();
        var failed = new ArrayList<String>();
        if (!world.inWorld()) failed.add("inWorld");
        if (!world.playerReady()) failed.add("playerReady");
        if (!world.worldReady()) failed.add("worldReady");
        if (!world.baritoneReady()) failed.add("baritoneReady");
        if (!world.localInputReady()) {
            if (!local.windowActive()) failed.add("windowActive");
            if (local.screenOpen()) failed.add("screenOpen");
            if (local.overlayOpen()) failed.add("overlayOpen");
        }
        if (sample.status().activeWorldTick() < CoreEngine.BOOTSTRAP_MIN_TICKS) failed.add("bootstrapReady");
        return failed;
    }

    private static List<Change> changes(Sample a, Sample b) {
        var result = new ArrayList<Change>();
        var left = a.world();
        var right = b.world();
        add(result, "windowActive", a.local().windowActive(), b.local().windowActive());
        add(result, "screenOpen", a.local().screenOpen(), b.local().screenOpen());
        add(result, "currentScreen", a.local().currentScreen(), b.local().currentScreen());
        add(result, "overlayOpen", a.local().overlayOpen(), b.local().overlayOpen());
        add(result, "inWorld", left.inWorld(), right.inWorld());
        add(result, "playerPresent", a.playerPresent(), b.playerPresent());
        add(result, "worldPresent", a.worldPresent(), b.worldPresent());
        add(result, "playerReady", left.playerReady(), right.playerReady());
        add(result, "worldReady", left.worldReady(), right.worldReady());
        add(result, "baritoneReady", left.baritoneReady(), right.baritoneReady());
        add(result, "localInputReady", left.localInputReady(), right.localInputReady());
        add(result, "bootstrapReady", a.status().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS,
                b.status().activeWorldTick() >= CoreEngine.BOOTSTRAP_MIN_TICKS);
        return List.copyOf(result);
    }

    private static void add(List<Change> result, String input, Object before, Object after) {
        if (!Objects.equals(before, after)) result.add(new Change(input, before, after));
    }
}
