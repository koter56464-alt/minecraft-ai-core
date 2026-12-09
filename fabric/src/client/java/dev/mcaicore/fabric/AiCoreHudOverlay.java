package dev.mcaicore.fabric;

import dev.mcaicore.ControlManager;
import dev.mcaicore.ControlOwner;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.GuardPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Lightweight native HUD overlay for Minecraft AI Core.
 * Renders live autonomy, control ownership, mission progress, and Guard status
 * according to the persisted {@link AiCoreConfig} HUD settings.
 */
final class AiCoreHudOverlay {
    private static final int PADDING = 5;
    private static final int MARGIN = 6;
    private static final int LINE_HEIGHT = 10;

    private static final int COLOR_TITLE = 0xFF7CE8FF;
    private static final int COLOR_OK = 0xFF7CFC9A;
    private static final int COLOR_WARN = 0xFFFFD369;
    private static final int COLOR_DANGER = 0xFFFF6B6B;
    private static final int COLOR_TEXT = 0xFFE8EEF5;
    private static final int COLOR_MUTED = 0xFFB0BCC8;

    record HudLine(String text, int color) { }

    private final AiCoreGuiController controller;

    AiCoreHudOverlay(AiCoreGuiController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || client.level == null) return;
        if (client.gui != null && client.gui.screen() instanceof AiCoreGuiScreen) return;

        AiCoreConfig config = controller.config();
        if (!config.hudEnabled()) return;

        AiCoreGuiController.LiveSnapshot snap = controller.snapshot();
        List<HudLine> lines = buildLines(config, snap);
        if (lines.isEmpty()) return;

        Font font = client.font;
        int maxWidth = 0;
        for (HudLine line : lines) {
            maxWidth = Math.max(maxWidth, font.width(line.text()));
        }
        int boxWidth = maxWidth + PADDING * 2;
        int boxHeight = lines.size() * LINE_HEIGHT + PADDING * 2 - 2;
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();

        int x = switch (config.hudPosition()) {
            case TOP_LEFT, BOTTOM_LEFT -> MARGIN;
            case TOP_RIGHT, BOTTOM_RIGHT -> Math.max(MARGIN, screenW - boxWidth - MARGIN);
        };
        int y = switch (config.hudPosition()) {
            case TOP_LEFT, TOP_RIGHT -> MARGIN;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> Math.max(MARGIN, screenH - boxHeight - 44);
        };

        int alpha = Math.round(config.hudBackgroundOpacity() * 2.55f);
        if (alpha > 0) {
            int bgColor = (alpha << 24) | 0x0D131A;
            graphics.fill(x, y, x + boxWidth, y + boxHeight, bgColor);
            int borderColor = ((Math.min(255, alpha + 50)) << 24) | borderRgb(snap);
            graphics.outline(x, y, boxWidth, boxHeight, borderColor);
        }

        int lineY = y + PADDING;
        for (HudLine line : lines) {
            graphics.text(font, line.text(), x + PADDING, lineY, line.color());
            lineY += LINE_HEIGHT;
        }
    }

    static List<HudLine> buildLines(AiCoreConfig config, AiCoreGuiController.LiveSnapshot snap) {
        List<HudLine> lines = new ArrayList<>();
        String autoTag = config.autonomyEnabled() ? "ON" : "OFF";
        int headerColor = snap.hold() == ControlManager.HumanHold.EMERGENCY_STOP
                ? COLOR_DANGER
                : !config.autonomyEnabled() ? COLOR_WARN : COLOR_TITLE;
        lines.add(new HudLine("AI Core [" + autoTag + "]  Owner: " + snap.owner(), headerColor));

        if (snap.hold() != ControlManager.HumanHold.NONE) {
            lines.add(new HudLine("Hold: " + snap.hold() + " (F9 to release)", COLOR_DANGER));
        } else if (snap.engineStatus() == CoreEngine.Status.AWAITING_EXPLICIT_COMMAND
                || snap.engineStatus() == CoreEngine.Status.BLOCKED) {
            lines.add(new HudLine("Status: " + snap.engineStatus() + " (F9 to clear)", COLOR_WARN));
        }

        int missionColor = snap.activeTaskId() != null || snap.c4SequenceActive() ? COLOR_OK : COLOR_TEXT;
        lines.add(new HudLine("Mission: " + snap.missionSummary(), missionColor));

        if (snap.guardMode() != CoreEngine.GuardMode.NONE || snap.guardAction() != GuardPlan.Action.NONE
                || snap.threatPresent() || !config.survivalGuardEnabled()) {
            String guardText = !config.survivalGuardEnabled() && snap.guardMode() == CoreEngine.GuardMode.NONE
                    && snap.guardAction() == GuardPlan.Action.NONE && !snap.threatPresent()
                    ? "Guard: CRITICAL ONLY"
                    : "Guard: " + snap.guardMode() + " / " + snap.guardAction()
                            + ("NONE".equals(snap.guardReason()) ? "" : " (" + snap.guardReason() + ")")
                            + (!config.survivalGuardEnabled() ? " [CRITICAL ONLY]" : "");
            int guardColor = snap.threatPresent() || snap.guardMode() != CoreEngine.GuardMode.NONE
                    ? COLOR_WARN : COLOR_MUTED;
            lines.add(new HudLine(guardText, guardColor));
        }

        if (config.hudDetailed()) {
            lines.add(new HudLine("Epoch: " + snap.controlEpoch()
                    + " | Engine: " + snap.engineStatus()
                    + " | Ready: " + (snap.autonomousReady() ? "YES" : "NO"), COLOR_MUTED));
            lines.add(new HudLine("Nav: " + (snap.baritonePathing() ? "PATHING" : snap.baritoneGoalActive() ? "GOAL" : "IDLE")
                    + " | Sprint: " + (snap.baritoneLiveAllowSprint() ? "ON" : "OFF")
                    + " | Scope: " + snap.baritoneScopeOwner(), COLOR_MUTED));
            lines.add(new HudLine("BG: " + (config.backgroundAutonomy() ? "ON" : "OFF")
                    + " (Bridge: " + (snap.bridgeEstopAvailable() ? "OK" : "OFF") + ")"
                    + " | Screen: " + (config.openScreenAutonomy() ? "ON" : "OFF")
                    + " | Prot: " + (config.protectStructures() ? "ON" : "OFF"), COLOR_MUTED));
            String homeText = snap.homeCoords() == null
                    ? "Not Set"
                    : snap.homeCoords() + (snap.atHome() ? " (at home)" : snap.homeVerified() ? " (safe)" : " (unsafe)");
            lines.add(new HudLine("Home: " + homeText, COLOR_MUTED));
        }
        return lines;
    }

    private static int borderRgb(AiCoreGuiController.LiveSnapshot snap) {
        if (snap.hold() == ControlManager.HumanHold.EMERGENCY_STOP) return 0xFF5555;
        if (snap.owner() == ControlOwner.GUARD || snap.threatPresent()) return 0xFFAA33;
        if (snap.owner() == ControlOwner.AGENT) return 0x55DD88;
        return 0x4E7A99;
    }
}
