package dev.mcaicore.fabric;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.mcaicore.C4OakMission;
import dev.mcaicore.C4TreeSearch;
import dev.mcaicore.StatusSnapshot;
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

    private final Supplier<StatusSnapshot> snapshots;
    private final Logger log;
    private volatile C4OakMission.State published;
    private volatile Reply reply;
    private Start start;

    C4Commands(Supplier<StatusSnapshot> snapshots, Logger log) {
        this.snapshots = snapshots;
        this.log = log;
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
                    }));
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

    private int queue(boolean llm, int radius) {
        var snapshot = snapshots.get();
        if (snapshot == null || !snapshot.inWorld() || start != null) return 0;
        start = new Start(snapshot.sessionId(), snapshot.controlEpoch(), snapshot.activeWorldTick() + 40, llm, radius);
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

    void tick(C4OakMission mission, StatusSnapshot snapshot, boolean integrated) {
        if (start != null) {
            var request = start;
            if (!integrated || !request.session().equals(snapshot.sessionId()) || request.epoch() != snapshot.controlEpoch()
                    || snapshot.activeWorldTick() >= request.deadline()) {
                start = null;
                log.warn("MCAICORE C4 start rejected: world, epoch or readiness");
            } else if (snapshot.inputReady() && !snapshot.paused()) {
                start = null;
                if (!mission.start(request.session(), request.epoch(), request.llm(), request.radius())) {
                    log.warn("MCAICORE C4 start rejected: control busy, unsafe HOME or input");
                }
            }
        }
        var pending = reply;
        mission.tick(pending == null ? null : pending.ticket(), pending == null ? null : pending.plan());
        publish(mission.state());
    }

    void invalidate(C4OakMission mission, String reason) {
        start = null;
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
