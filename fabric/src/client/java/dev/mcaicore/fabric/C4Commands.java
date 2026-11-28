package dev.mcaicore.fabric;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4Sequence;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import dev.mcaicore.C4TreeSearch;
import dev.mcaicore.StatusSnapshot;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;

/** Human starts through the client. MCP Fabric can read or answer one pending plan via command.run. */
final class C4Commands {
    private record Start(String session, long epoch, long deadline, boolean llm, int radius) { }
    private record Reply(String ticket, C4OakMission.Plan plan) { }

    private static final int BRIDGE_LIMIT = 16;
    private static final long BRIDGE_WINDOW = TimeUnit.SECONDS.toNanos(1);
    private final ArrayDeque<C4Sequence.Request> sequenceMailbox = new ArrayDeque<>();
    private long nextWindow;
    private int windowRequests;
    private C4Sequence sequence;
    private volatile C4Sequence.State sequenceState;
    private volatile String lastSequenceReply = "NONE";
    private volatile List<C4Sequence.Terminal> history = List.of();

    private final Supplier<StatusSnapshot> snapshots;
    private final Logger log;
    private final LongSupplier clock;
    private final LongSupplier clientTick;
    private volatile C4OakMission.State published;
    private volatile Reply reply;
    private Start start;
    private String lastStartWait;

    C4Commands(Supplier<StatusSnapshot> snapshots, Logger log, LongSupplier clock, LongSupplier clientTick) {
        this.snapshots = snapshots;
        this.log = log;
        this.clock = clock;
        this.clientTick = clientTick;
    }

    void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var root = literal("mcaicore-c4")
                    .then(literal("oak").executes(ctx -> queue(false, C4TreeSearch.DEFAULT_RADIUS))
                            .then(argument("radius", IntegerArgumentType.integer(1, 64))
                                    .executes(ctx -> queue(false, IntegerArgumentType.getInteger(ctx, "radius"))))
                            .then(literal("llm").executes(ctx -> queue(true, C4TreeSearch.DEFAULT_RADIUS))
                                    .then(argument("radius", IntegerArgumentType.integer(1, 64))
                                            .executes(ctx -> queue(true, IntegerArgumentType.getInteger(ctx, "radius"))))))
                    .then(literal("status").executes(ctx -> {
                        ctx.getSource().sendFeedback(Component.literal(status()));
                        return 1;
                    }));
            dispatcher.register(root);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            if (environment.includeDedicated && !environment.includeIntegrated) return;
            var root = Commands.literal("mcaicore-c4-bridge")
                    .requires(source -> !source.getServer().isDedicatedServer() && source.getEntity() == null)
                    .then(Commands.literal("status").executes(ctx -> {
                        ctx.getSource().sendSuccess(() -> Component.literal(status()), false);
                        return 1;
                    }))
                    .then(Commands.literal("sequence-status").executes(ctx -> {
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                "SESSION_CONFIRMED_TOTAL=" + (sequenceState == null ? "UNAVAILABLE" :
                                        sequenceState.sessionConfirmedTotal()) + " " + sequenceState
                                        + " lastCommand=" + lastSequenceReply), false);
                        return 1;
                    }))
                    .then(Commands.literal("sequence-history")
                            .then(Commands.argument("index", IntegerArgumentType.integer(0)).executes(ctx -> {
                                var records = history;
                                int index = IntegerArgumentType.getInteger(ctx, "index");
                                if (index >= records.size()) return 0;
                                ctx.getSource().sendSuccess(() -> Component.literal(records.get(index).toString()), false);
                                return 1;
                            })))
                    .then(Commands.literal("sequence")
                            .executes(ctx -> respond(ctx.getSource(), offerSequence("")))
                            .then(Commands.argument("payload", StringArgumentType.greedyString()).executes(ctx ->
                                    respond(ctx.getSource(), offerSequence(StringArgumentType.getString(ctx, "payload"))))));
            var ticket = Commands.argument("ticket", StringArgumentType.word());
            for (var plan : C4OakMission.Plan.values()) {
                ticket.then(Commands.literal(plan.name()).executes(ctx -> {
                    if (offer(StringArgumentType.getString(ctx, "ticket"), plan)) return 1;
                    ctx.getSource().sendFailure(Component.literal("C4 stale or answered plan ticket"));
                    return 0;
                }));
            }
            dispatcher.register(root.then(Commands.literal("plan").then(ticket)));
        });
    }

    private static int respond(net.minecraft.commands.CommandSourceStack source, String result) {
        if ("QUEUED_FOR_VALIDATION".equals(result)) {
            source.sendSuccess(() -> Component.literal(result), false);
            return 1;
        }
        source.sendFailure(Component.literal(result));
        return 0;
    }

    synchronized String offerSequence(String payload) {
        long now = clock.getAsLong();
        if (windowRequests == 0 || now - nextWindow >= 0) {
            nextWindow = now + BRIDGE_WINDOW;
            windowRequests = 0;
        }
        if (windowRequests >= BRIDGE_LIMIT) return "REJECTED_RATE_LIMIT";
        windowRequests++;
        var request = parseSequence(payload);
        if (request == null) return "REJECTED_SCHEMA";
        var state = sequenceState;
        if (state == null) return "REJECTED_NOT_READY";
        if (!request.session().equals(state.session())) return "REJECTED_SESSION_MISMATCH";
        if (request.epoch() != state.controlEpoch()) return "REJECTED_STALE_EPOCH";
        if (sequenceMailbox.size() >= BRIDGE_LIMIT) return "REJECTED_RATE_LIMIT";
        sequenceMailbox.addLast(request);
        return "QUEUED_FOR_VALIDATION";
    }

    static C4Sequence.Request parseSequence(String payload) {
        if (payload.length() > 290) return null;
        var fields = payload.strip().split("\\s+");
        if (fields.length < 5 || fields.length > 6) return null;
        try {
            var action = C4Sequence.Action.valueOf(fields[0].toUpperCase(Locale.ROOT));
            if ((action == C4Sequence.Action.ENQUEUE) != (fields.length == 6)) return null;
            var request = new C4Sequence.Request(action, fields[1], Long.parseLong(fields[2]), fields[3], fields[4],
                    fields.length == 6 ? Integer.parseInt(fields[5]) : 0);
            return request.valid() ? request : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    synchronized void attach(C4Sequence newSequence) {
        sequence = newSequence;
        sequenceMailbox.clear();
        sequenceState = null;
        history = List.of();
        lastSequenceReply = "NONE";
    }

    private synchronized List<C4Sequence.Request> drainMailbox() {
        var requests = List.copyOf(sequenceMailbox);
        sequenceMailbox.clear();
        return requests;
    }

    void syncSequence() {
        if (sequence == null) return;
        var previous = sequenceState;
        var state = sequence.state();
        if (previous == null || !java.util.Objects.equals(previous.session(), state.session())
                || previous.terminalCount() != state.terminalCount()) {
            history = sequence.history();
        }
        sequenceState = state;
    }

    void suspendSequence() {
        sequenceState = null;
        drainMailbox();
        if (sequence != null) sequence.failClosed("CONTROL_UNAVAILABLE");
    }

    boolean sequenceReserved() { return sequence != null && sequence.reserved(); }

    boolean isSequenceTask(String taskId) {
        return sequence != null && sequence.isActiveTask(taskId);
    }

    void observeSequence() {
        if (sequence == null) return;
        sequence.observe();
        syncSequence();
    }

    private int queue(boolean llm, int radius) {
        var snapshot = snapshots.get();
        String reason = null;
        if (snapshot == null) reason = "NO_SNAPSHOT";
        else if (!snapshot.inWorld()) reason = "NOT_IN_WORLD";
        else if (start != null) reason = "START_ALREADY_QUEUED";
        else if (sequenceReserved()) reason = "SEQUENCE_RESERVED";
        if (reason != null) {
            logStart("REJECTED", "QUEUE", reason, null, snapshot, null, null);
            return 0;
        }
        start = new Start(snapshot.sessionId(), snapshot.controlEpoch(), snapshot.activeWorldTick() + 40, llm, radius);
        lastStartWait = null;
        return 1;
    }

    private synchronized boolean offer(String ticket, C4OakMission.Plan plan) {
        var state = published;
        if (state == null || !ticket.equals(state.ticket()) || reply != null) return false;
        reply = new Reply(ticket, plan);
        return true;
    }

    String status() {
        var state = published;
        return "MCAICORE C4 " + (state == null ? "IDLE" : state);
    }

    void tick(C4OakMission mission, StatusSnapshot snapshot, boolean integrated, C4InputReadiness readiness) {
        if (sequence != null) {
            sequence.observe();
            for (var request : drainMailbox()) {
                String outcome = integrated ? sequence.submit(request) : "REJECTED_NOT_READY";
                lastSequenceReply = request.commandId() + "=" + outcome;
                log.info("MCAICORE C4 sequence command={} result={}", request.commandId(), outcome);
            }
            if (sequence.reserved()) {
                var request = start;
                start = null;
                if (request != null) {
                    logStart("REJECTED", "TICK", "SEQUENCE_RESERVED", request, snapshot, readiness, null);
                }
                sequence.tick();
                syncSequence();
                publish(mission.state());
                return;
            }
            syncSequence();
        }
        if (start != null) {
            var request = start;
            String rejection = tickRejection(snapshot, integrated, request.session(), request.epoch(), request.deadline());
            if (rejection != null) {
                start = null;
                logStart("REJECTED", "TICK", rejection, request, snapshot, readiness, null);
            } else if (snapshot.inputReady() && !snapshot.paused()) {
                start = null;
                var failed = mission.tryLocalStart(request.session(), request.epoch(), request.llm(), request.radius());
                if (failed != null) {
                    var checked = failed.checked() == null ? snapshot : failed.checked();
                    String check = failed.engineRejection() == null ? "MISSION" : "ENGINE";
                    logStart("REJECTED", check, failed.reason(), request, checked, readiness, failed.attemptedTaskId());
                }
            } else {
                String wait = readiness.startWaitReason(snapshot.paused());
                if (!wait.equals(lastStartWait)) {
                    lastStartWait = wait;
                    logStart("WAITING", "TICK", wait, request, snapshot, readiness, null);
                }
            }
        }
        var pending = reply;
        mission.tick(pending == null ? null : pending.ticket(), pending == null ? null : pending.plan());
        publish(mission.state());
    }

    static String tickRejection(StatusSnapshot snapshot, boolean integrated, String session, long epoch, long deadline) {
        if (!integrated) return "NO_INTEGRATED_SERVER";
        if (!session.equals(snapshot.sessionId())) return "SESSION_MISMATCH";
        if (epoch != snapshot.controlEpoch()) return "STALE_EPOCH";
        return snapshot.activeWorldTick() >= deadline ? "START_DEADLINE_EXPIRED" : null;
    }

    private void logStart(String result, String check, String reason, Start request, StatusSnapshot snapshot,
                          C4InputReadiness readiness, String attemptedTaskId) {
        String format = "MCAICORE C4 start_admission result={} check={} reason={} clientTick={} "
                                + "requestedEpoch={} controlEpoch={} sessionMatches={} activeWorldTick={} deadline={} "
                                + "taskId={} attemptedTaskId={} leaseExpiresInTicks={} owner={} hold={} status={} "
                                + "inWorld={} inputReady={} paused={} guardActive={} threatPresent={} manualMovementActive={} "
                                + "windowActive={} screenOpen={} chatScreen={} overlayOpen={} baritone={}";
        Object[] values = {
                        result, check, reason, readiness == null ? clientTick.getAsLong() : readiness.clientTick(),
                        request == null ? null : request.epoch(), snapshot == null ? null : snapshot.controlEpoch(),
                        request == null || snapshot == null ? null : request.session().equals(snapshot.sessionId()),
                        snapshot == null ? null : snapshot.activeWorldTick(), request == null ? null : request.deadline(),
                        snapshot == null ? null : snapshot.activeTaskId(), attemptedTaskId,
                        snapshot == null ? null : snapshot.leaseExpiresInTicks(),
                        snapshot == null ? null : snapshot.owner(), snapshot == null ? null : snapshot.hold(),
                        snapshot == null ? null : snapshot.status(), snapshot == null ? null : snapshot.inWorld(),
                        snapshot == null ? null : snapshot.inputReady(), snapshot == null ? null : snapshot.paused(),
                        snapshot == null ? null : snapshot.guardActive(), snapshot == null ? null : snapshot.threatPresent(),
                        snapshot == null ? null : snapshot.manualMovementActive(),
                        readiness == null ? null : readiness.windowActive(), readiness == null ? null : readiness.screenOpen(),
                        readiness == null ? null : readiness.chatScreen(), readiness == null ? null : readiness.overlayOpen(),
                        snapshot == null ? null : snapshot.baritone()
        };
        if ("WAITING".equals(result)) log.info(format, values);
        else log.warn(format, values);
    }

    void invalidate(C4OakMission mission, String reason) {
        start = null;
        drainMailbox();
        if (mission != null) {
            mission.cancel(reason);
            publish(mission.state());
        }
    }

    private synchronized void publish(C4OakMission.State state) {
        if (!state.equals(published)) log.info("MCAICORE C4 {}", state);
        if (reply != null && !reply.ticket().equals(state.ticket())) reply = null;
        published = state;
    }
}
