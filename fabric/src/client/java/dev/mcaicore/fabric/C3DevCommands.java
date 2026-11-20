package dev.mcaicore.fabric;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/** Commands run after the next clock/input sample, with one slot for a delayed start. */
final class C3DevCommands {
    private enum Action { START, RENEW, STOP }
    private record Request(Action action, String block, int count, int radius, int delay,
                           Long epoch, String taskId, String reason) { }
    private record Pending(Request request, FabricClientCommandSource source, long due) { }

    private final Supplier<StatusSnapshot> snapshots;
    private final Logger log;
    private Pending delayedStart;
    private Pending immediate;

    C3DevCommands(Supplier<StatusSnapshot> snapshots, Logger log) {
        this.snapshots = snapshots;
        this.log = log;
    }

    void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var root = literal("mcaicore");
            for (Action action : Action.values()) {
                root.then(literal(action.name().toLowerCase(java.util.Locale.ROOT))
                        .executes(ctx -> submit(action, "", ctx.getSource()))
                        .then(argument("args", StringArgumentType.greedyString()).executes(ctx ->
                                submit(action, StringArgumentType.getString(ctx, "args"), ctx.getSource()))));
            }
            dispatcher.register(root.then(literal("status").executes(ctx -> {
                report(ctx.getSource(), "status " + snapshots.get());
                return 1;
            })));
        });
    }

    private int submit(Action action, String args, FabricClientCommandSource source) {
        try {
            Request request = parse(action, args);
            StatusSnapshot snapshot = snapshots.get();
            if (snapshot == null || !snapshot.inWorld()) throw new IllegalArgumentException("No active world");
            var pending = new Pending(request, source, snapshot.activeWorldTick() + request.delay());
            if (request.delay() > 0) {
                if (delayedStart != null) throw new IllegalArgumentException("Delayed start slot is occupied");
                delayedStart = pending;
                report(source, "start scheduled activeWorldTick=" + pending.due());
            } else {
                if (immediate != null) throw new IllegalArgumentException("Command pending on the next tick");
                immediate = pending;
            }
            return 1;
        } catch (IllegalArgumentException ex) {
            source.sendError(Component.literal("MCAICORE " + ex.getMessage()));
            return 0;
        }
    }

    void tick(CoreEngine engine, Runnable onStart) {
        if (immediate != null) {
            var pending = immediate;
            immediate = null;
            execute(engine, pending.request(), pending.source(), onStart);
        }
        var snapshot = engine.statusSnapshot();
        if (delayedStart != null && !snapshot.paused() && snapshot.activeWorldTick() >= delayedStart.due()) {
            var pending = delayedStart;
            delayedStart = null;
            execute(engine, pending.request(), pending.source(), onStart);
        }
    }

    void reset() { delayedStart = null; immediate = null; }

    void hotkey(CoreEngine engine, Runnable onStart) {
        execute(engine, new Request(Action.START, "minecraft:stone", 1, 8, 0, null, null, null),
                null, onStart);
    }

    private void execute(CoreEngine engine, Request request, FabricClientCommandSource source, Runnable onStart) {
        var snapshot = engine.statusSnapshot();
        long epoch = request.epoch() == null ? snapshot.controlEpoch() : request.epoch();
        String task = request.taskId();
        if (task == null) {
            task = request.action() == Action.START ? UUID.randomUUID().toString() : snapshot.activeTaskId();
        }
        String command = UUID.randomUUID().toString();
        var result = switch (request.action()) {
            case START -> engine.startExternalTask(snapshot.sessionId(), epoch, command, task,
                    request.block(), request.count(), request.radius());
            case RENEW -> engine.renewExternalTask(snapshot.sessionId(), epoch, command, task);
            case STOP -> engine.stopExternalTask(snapshot.sessionId(), epoch, command, task, request.reason());
        };
        if (result.accepted() && request.action() == Action.START && engine.currentToken() != null) onStart.run();
        report(source, request.action().name().toLowerCase(java.util.Locale.ROOT) + " outcome="
                + (result.accepted() ? "ACCEPTED" : result.rejection())
                + " retryable=" + result.retryable() + " taskId=" + task
                + " requestedEpoch=" + epoch + " controlEpoch=" + engine.statusSnapshot().controlEpoch());
    }

    private void report(FabricClientCommandSource source, String message) {
        log.info("MCAICORE dev {}", message);
        if (source != null) source.sendFeedback(Component.literal("MCAICORE " + message));
    }

    private static Request parse(Action action, String args) {
        var positional = new ArrayList<String>();
        Map<String, String> flags = new HashMap<>();
        String[] parts = args.isBlank() ? new String[0] : args.strip().split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (!part.startsWith("--")) {
                positional.add(part);
                continue;
            }
            boolean allowed = part.equals("--epoch") || part.equals("--task")
                    || (action == Action.START && (part.equals("--radius") || part.equals("--delay")));
            if (!allowed || i + 1 == parts.length || parts[i + 1].startsWith("--")
                    || flags.putIfAbsent(part, parts[++i]) != null) {
                throw new IllegalArgumentException("Invalid or repeated option " + part);
            }
        }
        if ((action == Action.START && positional.size() != 2)
                || (action == Action.RENEW && !positional.isEmpty())) {
            throw new IllegalArgumentException("Expected start <blockId> <count>, or renew with optional flags");
        }
        int delay = Integer.parseInt(flags.getOrDefault("--delay", "0"));
        if (delay < 0) throw new IllegalArgumentException("--delay must be non-negative");
        return new Request(action, action == Action.START ? positional.getFirst() : null,
                action == Action.START ? Integer.parseInt(positional.getLast()) : 0,
                Integer.parseInt(flags.getOrDefault("--radius", "8")), delay,
                flags.containsKey("--epoch") ? Long.valueOf(flags.get("--epoch")) : null, flags.get("--task"),
                action == Action.STOP ? String.join(" ", positional) : null);
    }
}
