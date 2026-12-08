package dev.mcaicore.fabric.server;

import dev.mcaicore.CoreEngine.Token;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import java.util.ArrayDeque;
import java.util.UUID;

/** Capture provenance before the ordered integrated connection copies the vanilla packet. */
public record BreakOrigin(Token token, BlockPos pos) {
    public static final ScopedValue<BreakOrigin> CURRENT = ScopedValue.newInstance();
    private record Sent(Action action, BlockPos pos, int sequence, Token token) {}
    static final class Pending {
        private final ArrayDeque<Sent> actions = new ArrayDeque<>();
        private boolean overflow;

        void send(ServerboundPlayerActionPacket p, Token token) {
            if (overflow) return;
            if (actions.size() == 4096) {
                actions.clear();
                overflow = true;
                return;
            }
            actions.addLast(new Sent(p.getAction(), p.getPos().immutable(), p.getSequence(), token));
        }

        BreakOrigin receive(ServerboundPlayerActionPacket p) {
            var sent = actions.peekFirst();
            if (sent == null || sent.action != p.getAction() || sent.sequence != p.getSequence()
                    || !sent.pos.equals(p.getPos())) return null;
            actions.removeFirst();
            return sent.token == null ? null : new BreakOrigin(sent.token, sent.pos);
        }
    }

    private static Object server;
    private static UUID player;
    private static Pending pending = new Pending();

    public static synchronized void sent(Object integratedServer, UUID localPlayer, ServerboundPlayerActionPacket p, Token token) {
        if (server != integratedServer || !localPlayer.equals(player)) {
            pending = new Pending();
            server = integratedServer;
            player = localPlayer;
        }
        pending.send(p, token);
    }

    public static synchronized BreakOrigin received(Object sourceServer, UUID sourcePlayer, ServerboundPlayerActionPacket p) {
        return sourceServer == server && sourcePlayer.equals(player) ? pending.receive(p) : null;
    }

    public static synchronized void disconnect() {
        server = null;
        player = null;
        pending = new Pending();
    }

    public static BreakOrigin at(BlockPos pos) {
        var origin = CURRENT.isBound() ? CURRENT.get() : null;
        return origin != null && origin.pos.equals(pos) ? origin : null;
    }

    public static boolean permits(BlockPos pos, Token armed) {
        var origin = at(pos);
        return origin != null && origin.token.equals(armed);
    }
}
