package dev.mcaicore.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mcaicore.ControlManager;
import dev.mcaicore.CoreEngine;
import java.util.Objects;
import java.util.function.IntConsumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Native non-pausing in-game control and configuration screen for Minecraft AI Core.
 *
 * <p>Extends {@link AiCoreConfigScreen} so the integrated world keeps ticking and supported
 * autonomous missions remain active when {@code openScreenAutonomy} is enabled.
 */
public final class AiCoreGuiScreen extends AiCoreConfigScreen {
    enum AdvancedTab {
        AUTONOMY("Autonomy & Baritone"),
        SURVIVAL_HUD("Survival & HUD"),
        DIAGNOSTICS("Diagnostics & Config");

        private final String label;

        AdvancedTab(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    private static final int COLOR_PANEL_BG = 0xD810161E;
    private static final int COLOR_PANEL_BORDER = 0xFF3E637F;
    private static final int COLOR_SECTION_BG = 0xB818222E;
    private static final int COLOR_TITLE = 0xFF7CE8FF;
    private static final int COLOR_TEXT = 0xFFE8EEF5;
    private static final int COLOR_MUTED = 0xFFAAB8C6;
    private static final int COLOR_OK = 0xFF7CFC9A;
    private static final int COLOR_WARN = 0xFFFFD369;
    private static final int COLOR_DANGER = 0xFFFF6B6B;

    private final AiCoreGuiController controller;
    private final KeyMapping toggleKey;
    private AdvancedTab activeTab = AdvancedTab.AUTONOMY;
    private String feedbackMessage = "";
    private boolean feedbackError;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    // Dynamic action buttons updated on every tick.
    private Button estopButton;
    private Button releaseButton;
    private Button cancelMissionButton;
    private Button setHomeButton;
    private Button returnHomeButton;

    // Contextually gated setting widgets.
    private CycleButton<Boolean> autoEatToggle;
    private IntRangeSlider autoEatSlider;
    private IntRangeSlider lowHealthSlider;
    private IntRangeSlider lowAirSlider;
    private IntRangeSlider eatTimeoutSlider;
    private CycleButton<Boolean> protectToolToggle;
    private CycleButton<Boolean> hostileThreatToggle;
    private CycleButton<AiCoreConfig.HudPosition> hudPosButton;
    private CycleButton<Boolean> hudDetailButton;
    private IntRangeSlider hudOpacitySlider;

    AiCoreGuiScreen(AiCoreGuiController controller, KeyMapping toggleKey) {
        super(Component.literal("Minecraft AI Core"));
        this.controller = Objects.requireNonNull(controller, "controller");
        this.toggleKey = toggleKey;
        var load = controller.configLoadResult();
        if (load != null && load.neededRecoveryOrMigration()) {
            feedbackMessage = "Config " + load.status()
                    + (load.recoveredKeys().isEmpty() ? "" : " (" + String.join(", ", load.recoveredKeys()) + ")");
            feedbackError = load.status() == AiCoreConfig.LoadStatus.RECOVERED_CORRUPT_FILE;
        }
    }

    AiCoreConfig.UiMode currentMode() {
        return controller.config().uiMode();
    }

    AdvancedTab activeTab() {
        return activeTab;
    }

    void selectTab(AdvancedTab tab) {
        this.activeTab = Objects.requireNonNull(tab, "tab");
        rebuildWidgets();
    }

    String feedbackMessage() {
        return feedbackMessage;
    }

    @Override
    protected void init() {
        clearDynamicRefs();
        AiCoreConfig cfg = controller.config();

        panelW = Math.min(420, Math.max(320, width - 12));
        panelH = Math.min(226, Math.max(210, height - 10));
        panelX = Math.max(4, (width - panelW) / 2);
        panelY = Math.max(4, (height - panelH) / 2);

        int innerX = panelX + 8;
        int innerW = panelW - 16;

        // Header buttons: Mode toggle + Close.
        int closeW = 46;
        int modeW = 114;
        int headerY = panelY + 5;
        addRenderableWidget(Button.builder(
                        Component.literal("Mode: " + cfg.uiMode().label()),
                        b -> {
                            AiCoreConfig.UiMode next = controller.config().uiMode() == AiCoreConfig.UiMode.SIMPLE
                                    ? AiCoreConfig.UiMode.ADVANCED : AiCoreConfig.UiMode.SIMPLE;
                            applyConfigUpdate(c -> c.withUiMode(next));
                            rebuildWidgets();
                        })
                .bounds(panelX + panelW - 8 - closeW - 4 - modeW, headerY, modeW, 18)
                .tooltip(Tooltip.create(Component.literal("Switch between Simple and Advanced interface modes")))
                .build());

        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(panelX + panelW - 8 - closeW, headerY, closeW, 18)
                .build());

        // Quick Safety & Mission Action Bar (always visible in both modes).
        int actionY = panelY + 53;
        int gap = 3;
        int btnW = (innerW - gap * 4) / 5;
        int ax = innerX;

        estopButton = addRenderableWidget(Button.builder(
                        Component.literal("\u00A7cE-STOP (F8)"),
                        b -> recordFeedback(controller.emergencyStop()))
                .bounds(ax, actionY, btnW, 18)
                .tooltip(Tooltip.create(Component.literal("Immediate Emergency Stop: halts all autonomous & Guard movement and latches HUMAN hold")))
                .build());
        ax += btnW + gap;

        releaseButton = addRenderableWidget(Button.builder(
                        Component.literal("Release (F9)"),
                        b -> recordFeedback(controller.releaseControl()))
                .bounds(ax, actionY, btnW, 18)
                .tooltip(Tooltip.create(Component.literal("Release human hold or clear awaiting-command state without resuming cancelled missions")))
                .build());
        ax += btnW + gap;

        cancelMissionButton = addRenderableWidget(Button.builder(
                        Component.literal("Cancel Task"),
                        b -> recordFeedback(controller.cancelMission()))
                .bounds(ax, actionY, btnW, 18)
                .tooltip(Tooltip.create(Component.literal("Cleanly cancel active mission, sequence, or pending start without latching Emergency Stop")))
                .build());
        ax += btnW + gap;

        setHomeButton = addRenderableWidget(Button.builder(
                        Component.literal("Set HOME"),
                        b -> recordFeedback(controller.setHome()))
                .bounds(ax, actionY, btnW, 18)
                .tooltip(Tooltip.create(Component.literal("Validate current position and save safe HOME anchor (F7)")))
                .build());
        ax += btnW + gap;

        int lastW = (innerX + innerW) - ax;
        returnHomeButton = addRenderableWidget(Button.builder(
                        Component.literal("Return HOME"),
                        b -> recordFeedback(controller.returnHome()))
                .bounds(ax, actionY, lastW, 18)
                .tooltip(Tooltip.create(Component.literal("Request safe navigation back to verified HOME anchor (F10)")))
                .build());

        if (cfg.uiMode() == AiCoreConfig.UiMode.SIMPLE) {
            initSimpleBody(cfg, innerX, panelY + 78, innerW);
        } else {
            initAdvancedBody(cfg, innerX, panelY + 75, innerW);
        }

        syncDynamicState();
    }

    private void clearDynamicRefs() {
        estopButton = null;
        releaseButton = null;
        cancelMissionButton = null;
        setHomeButton = null;
        returnHomeButton = null;
        autoEatToggle = null;
        autoEatSlider = null;
        lowHealthSlider = null;
        lowAirSlider = null;
        eatTimeoutSlider = null;
        protectToolToggle = null;
        hostileThreatToggle = null;
        hudPosButton = null;
        hudDetailButton = null;
        hudOpacitySlider = null;
    }

    private void initSimpleBody(AiCoreConfig cfg, int x, int startY, int w) {
        int colGap = 6;
        int colW = (w - colGap) / 2;
        int rightX = x + colW + colGap;
        int step = 22;
        int y = startY;

        addToggle(x, y, colW, "Autonomy", cfg.autonomyEnabled(),
                "Master autonomous execution toggle. Turning OFF cancels active missions safely without disabling SurvivalGuard.",
                val -> applyConfigUpdate(c -> c.withAutonomyEnabled(val)));
        addToggle(rightX, y, colW, "Baritone Sprint", cfg.baritoneAllowSprint(),
                "Controls Baritone allowSprint safely during and outside active C4 navigation.",
                val -> applyConfigUpdate(c -> c.withBaritoneAllowSprint(val)));

        y += step;
        var load = controller.configLoadResult();
        boolean bgForced = load != null && load.backgroundForced();
        boolean screenForced = load != null && load.openScreenForced();
        var bgBtn = addToggle(x, y, colW, "Background Autonomy", cfg.backgroundAutonomy(),
                bgForced ? "Forced by JVM property -D" + C4ExecutionSettings.BACKGROUND_PROPERTY
                        : "Allow autonomy while game window is unfocused (requires authenticated MCPFabric bridge E-stop).",
                val -> applyConfigUpdate(c -> c.withBackgroundAutonomy(val)));
        bgBtn.active = !bgForced;
        var screenBtn = addToggle(rightX, y, colW, "Open-Screen Autonomy", cfg.openScreenAutonomy(),
                screenForced ? "Forced by JVM property -D" + C4ExecutionSettings.OPEN_SCREEN_PROPERTY
                        : "Allow autonomy to continue while Inventory, Chat, or AI Core GUI is open.",
                val -> applyConfigUpdate(c -> c.withOpenScreenAutonomy(val)));
        screenBtn.active = !screenForced;

        y += step;
        addToggle(x, y, colW, "Guard Interventions", cfg.survivalGuardEnabled(),
                "Disables health retreat, starvation response, auto-eat and tool protection. Lava/fire escape, drowning rescue, Return HOME and F8 always remain active.",
                val -> {
                    applyConfigUpdate(c -> c.withSurvivalGuardEnabled(val));
                    syncDynamicState();
                });
        autoEatToggle = addToggle(rightX, y, colW, "Auto-Eat", cfg.autoEatEnabled(),
                "Automatically eat hotbar food when hunger drops to or below the configured threshold.",
                val -> {
                    applyConfigUpdate(c -> c.withAutoEatEnabled(val));
                    syncDynamicState();
                });

        y += step;
        autoEatSlider = addRenderableWidget(new IntRangeSlider(
                x, y, colW, 18, "Auto-Eat Food <= ", "",
                AiCoreConfig.MIN_EAT_FOOD_THRESHOLD, AiCoreConfig.MAX_EAT_FOOD_THRESHOLD,
                cfg.autoEatFoodThreshold(),
                val -> applyConfigUpdate(c -> c.withAutoEatFoodThreshold(val))));
        addToggle(rightX, y, colW, "HUD Overlay", cfg.hudEnabled(),
                "Toggle the on-screen AI Core status HUD overlay.",
                val -> {
                    applyConfigUpdate(c -> c.withHudEnabled(val));
                    syncDynamicState();
                });

        y += step;
        hudPosButton = addRenderableWidget(CycleButton.<AiCoreConfig.HudPosition>builder(
                        pos -> Component.literal(pos.label()), cfg.hudPosition())
                .withValues(AiCoreConfig.HudPosition.values())
                .create(x, y, colW, 18, Component.literal("HUD Position"),
                        (btn, val) -> applyConfigUpdate(c -> c.withHudPosition(val))));
        hudDetailButton = addRenderableWidget(CycleButton.booleanBuilder(
                        Component.literal("Detailed"), Component.literal("Compact"), cfg.hudDetailed())
                .create(rightX, y, colW, 18, Component.literal("HUD Detail"),
                        (btn, val) -> applyConfigUpdate(c -> c.withHudDetailed(val))));
    }

    private void initAdvancedBody(AiCoreConfig cfg, int x, int tabY, int w) {
        int tabGap = 4;
        int tabW = (w - tabGap * 2) / 3;
        int tx = x;
        for (AdvancedTab tab : AdvancedTab.values()) {
            boolean selected = tab == activeTab;
            int widthHere = tab == AdvancedTab.DIAGNOSTICS ? (x + w - tx) : tabW;
            Button tabBtn = addRenderableWidget(Button.builder(
                            Component.literal((selected ? "\u00A7b" : "") + tab.label()),
                            b -> selectTab(tab))
                    .bounds(tx, tabY, widthHere, 18)
                    .build());
            tabBtn.active = !selected;
            tx += widthHere + tabGap;
        }

        int bodyY = tabY + 23;
        switch (activeTab) {
            case AUTONOMY -> initAdvancedAutonomyTab(cfg, x, bodyY, w);
            case SURVIVAL_HUD -> initAdvancedSurvivalHudTab(cfg, x, bodyY, w);
            case DIAGNOSTICS -> initAdvancedDiagnosticsTab(x, bodyY, w);
        }
    }

    private void initAdvancedAutonomyTab(AiCoreConfig cfg, int x, int startY, int w) {
        int colGap = 6;
        int colW = (w - colGap) / 2;
        int rightX = x + colW + colGap;
        int step = 21;
        int y = startY;

        var load = controller.configLoadResult();
        boolean bgForced = load != null && load.backgroundForced();
        boolean screenForced = load != null && load.openScreenForced();
        addToggle(x, y, colW, "Autonomy", cfg.autonomyEnabled(),
                "Master autonomous execution toggle. Turning OFF cancels active missions safely.",
                val -> applyConfigUpdate(c -> c.withAutonomyEnabled(val)));
        var bgBtn = addToggle(rightX, y, colW, "Background Autonomy", cfg.backgroundAutonomy(),
                bgForced ? "Forced by JVM property -D" + C4ExecutionSettings.BACKGROUND_PROPERTY
                        : "Independent opt-in unfocused autonomy. Requires active authenticated MCPFabric bridge E-stop.",
                val -> applyConfigUpdate(c -> c.withBackgroundAutonomy(val)));
        bgBtn.active = !bgForced;

        y += step;
        var screenBtn = addToggle(x, y, colW, "Open-Screen Autonomy", cfg.openScreenAutonomy(),
                screenForced ? "Forced by JVM property -D" + C4ExecutionSettings.OPEN_SCREEN_PROPERTY
                        : "Independent opt-in autonomy while Inventory, Chat, or AI Core GUI is open.",
                val -> applyConfigUpdate(c -> c.withOpenScreenAutonomy(val)));
        screenBtn.active = !screenForced;
        addToggle(rightX, y, colW, "Baritone allowSprint", cfg.baritoneAllowSprint(),
                "Applies live to Baritone and updates C4 native navigation snapshot without breaking active routes.",
                val -> applyConfigUpdate(c -> c.withBaritoneAllowSprint(val)));

        y += step;
        addToggle(x, y, colW, "Sprint Ascends", cfg.baritoneSprintAscends(),
                "Baritone sprintAscends preference. C4 safe-nav legs clamp sprint tricks off until leg completion.",
                val -> applyConfigUpdate(c -> c.withBaritoneSprintAscends(val)));
        addToggle(rightX, y, colW, "Sprint In Water", cfg.baritoneSprintInWater(),
                "Baritone sprintInWater preference. C4 safe-nav legs clamp sprint tricks off until leg completion.",
                val -> applyConfigUpdate(c -> c.withBaritoneSprintInWater(val)));

        y += step;
        addToggle(x, y, colW, "Sprint Jumping", cfg.baritoneSprintJumping(),
                "Baritone sprintJumping preference. C4 safe-nav legs clamp sprint tricks off until leg completion.",
                val -> applyConfigUpdate(c -> c.withBaritoneSprintJumping(val)));
        addToggle(rightX, y, colW, "Protect Structures", cfg.protectStructures(),
                "Protect villages, player-built houses, chests, workstations, and beehives during autonomous harvesting.",
                val -> applyConfigUpdate(c -> c.withProtectStructures(val)));
    }

    private void initAdvancedSurvivalHudTab(AiCoreConfig cfg, int x, int startY, int w) {
        int colGap = 6;
        int colW = (w - colGap) / 2;
        int rightX = x + colW + colGap;
        int step = 20;
        int y = startY;

        addToggle(x, y, colW, "Guard Interventions", cfg.survivalGuardEnabled(),
                "Disables health retreat, starvation response, auto-eat and tool protection. Lava/fire escape, drowning rescue, Return HOME and F8 always remain active.",
                val -> {
                    applyConfigUpdate(c -> c.withSurvivalGuardEnabled(val));
                    syncDynamicState();
                });
        autoEatToggle = addToggle(rightX, y, colW, "Auto-Eat", cfg.autoEatEnabled(),
                "Allow SurvivalGuard to eat hotbar food automatically when hungry.",
                val -> {
                    applyConfigUpdate(c -> c.withAutoEatEnabled(val));
                    syncDynamicState();
                });

        y += step;
        autoEatSlider = addRenderableWidget(new IntRangeSlider(
                x, y, colW, 18, "Auto-Eat <= ", " food",
                AiCoreConfig.MIN_EAT_FOOD_THRESHOLD, AiCoreConfig.MAX_EAT_FOOD_THRESHOLD,
                cfg.autoEatFoodThreshold(),
                val -> applyConfigUpdate(c -> c.withAutoEatFoodThreshold(val))));
        lowHealthSlider = addRenderableWidget(new IntRangeSlider(
                rightX, y, colW, 18, "Retreat <= ", " HP",
                AiCoreConfig.MIN_LOW_HEALTH_THRESHOLD, AiCoreConfig.MAX_LOW_HEALTH_THRESHOLD,
                cfg.lowHealthRetreatThreshold(),
                val -> applyConfigUpdate(c -> c.withLowHealthRetreatThreshold(val))));

        y += step;
        lowAirSlider = addRenderableWidget(new IntRangeSlider(
                x, y, colW, 18, "Seek Air <= ", " air",
                AiCoreConfig.MIN_LOW_AIR_THRESHOLD, AiCoreConfig.MAX_LOW_AIR_THRESHOLD,
                cfg.lowAirThreshold(),
                val -> applyConfigUpdate(c -> c.withLowAirThreshold(val))));
        eatTimeoutSlider = addRenderableWidget(new IntRangeSlider(
                rightX, y, colW, 18, "Eat Timeout: ", "t",
                AiCoreConfig.MIN_EAT_TIMEOUT_TICKS, AiCoreConfig.MAX_EAT_TIMEOUT_TICKS,
                cfg.eatTimeoutTicks(),
                val -> applyConfigUpdate(c -> c.withEatTimeoutTicks(val))));

        y += step;
        int triGap = 4;
        int triW = (w - triGap * 2) / 3;
        protectToolToggle = addToggle(x, y, triW, "Tool Guard", cfg.protectCriticalTool(),
                "Stop mining when main-hand tool remaining durability drops to 2 or fewer uses.",
                val -> applyConfigUpdate(c -> c.withProtectCriticalTool(val)));
        hostileThreatToggle = addToggle(x + triW + triGap, y, triW, "Threat Retreat", cfg.hostileThreatRetreat(),
                "Retreat when a Creeper is about to explode or a close hostile mob has line-of-sight.",
                val -> applyConfigUpdate(c -> c.withHostileThreatRetreat(val)));
        addToggle(x + (triW + triGap) * 2, y, w - (triW + triGap) * 2, "HUD", cfg.hudEnabled(),
                "Toggle the on-screen AI Core status HUD overlay.",
                val -> {
                    applyConfigUpdate(c -> c.withHudEnabled(val));
                    syncDynamicState();
                });

        y += step;
        hudPosButton = addRenderableWidget(CycleButton.<AiCoreConfig.HudPosition>builder(
                        pos -> Component.literal(pos.label()), cfg.hudPosition())
                .withValues(AiCoreConfig.HudPosition.values())
                .create(x, y, triW, 18, Component.literal("Pos"),
                        (btn, val) -> applyConfigUpdate(c -> c.withHudPosition(val))));
        hudDetailButton = addRenderableWidget(CycleButton.booleanBuilder(
                        Component.literal("Detailed"), Component.literal("Compact"), cfg.hudDetailed())
                .create(x + triW + triGap, y, triW, 18, Component.literal("HUD"),
                        (btn, val) -> applyConfigUpdate(c -> c.withHudDetailed(val))));
        hudOpacitySlider = addRenderableWidget(new IntRangeSlider(
                x + (triW + triGap) * 2, y, w - (triW + triGap) * 2, 18, "BG ", "%",
                AiCoreConfig.MIN_HUD_OPACITY, AiCoreConfig.MAX_HUD_OPACITY,
                cfg.hudBackgroundOpacity(),
                val -> applyConfigUpdate(c -> c.withHudBackgroundOpacity(val))));
    }

    private void initAdvancedDiagnosticsTab(int x, int startY, int w) {
        addRenderableWidget(Button.builder(
                        Component.literal("Reset All Defaults"),
                        b -> {
                            recordFeedback(controller.resetDefaults());
                            rebuildWidgets();
                        })
                .bounds(x, startY + 80, 128, 18)
                .tooltip(Tooltip.create(Component.literal("Restore all settings to safe defaults and persist to mcaicore.properties")))
                .build());
    }

    private CycleButton<Boolean> addToggle(int x, int y, int w, String label, boolean initial,
                                           String tooltip, java.util.function.Consumer<Boolean> onChange) {
        return addRenderableWidget(CycleButton.onOffBuilder(initial)
                .withTooltip(val -> Tooltip.create(Component.literal(tooltip)))
                .create(x, y, w, 18, Component.literal(label), (btn, val) -> onChange.accept(val)));
    }

    private void applyConfigUpdate(java.util.function.UnaryOperator<AiCoreConfig> updater) {
        recordFeedback(controller.updateConfig(updater));
    }

    private void recordFeedback(AiCoreGuiController.ActionResult result) {
        if (result == null) return;
        feedbackMessage = result.message();
        feedbackError = !result.ok();
        syncDynamicState();
    }

    void syncDynamicState() {
        AiCoreGuiController.LiveSnapshot snap = controller.snapshot();
        AiCoreConfig cfg = controller.config();

        if (estopButton != null) estopButton.active = snap.inWorld();
        if (releaseButton != null) releaseButton.active = snap.inWorld() && snap.canReleaseControl();
        if (cancelMissionButton != null) cancelMissionButton.active = snap.inWorld() && snap.missionCancellable();
        if (setHomeButton != null) setHomeButton.active = snap.inWorld() && snap.canSetHome();
        if (returnHomeButton != null) returnHomeButton.active = snap.inWorld() && snap.canReturnHome();

        boolean guardOn = cfg.survivalGuardEnabled();
        if (autoEatToggle != null) autoEatToggle.active = guardOn;
        if (autoEatSlider != null) autoEatSlider.active = guardOn && cfg.autoEatEnabled();
        if (lowHealthSlider != null) lowHealthSlider.active = guardOn;
        // Drowning rescue is life-critical and always active, so Seek Air remains adjustable.
        if (lowAirSlider != null) lowAirSlider.active = true;
        if (eatTimeoutSlider != null) eatTimeoutSlider.active = guardOn && cfg.autoEatEnabled();
        if (protectToolToggle != null) protectToolToggle.active = guardOn;
        if (hostileThreatToggle != null) hostileThreatToggle.active = guardOn;

        boolean hudOn = cfg.hudEnabled();
        if (hudPosButton != null) hudPosButton.active = hudOn;
        if (hudDetailButton != null) hudDetailButton.active = hudOn;
        if (hudOpacitySlider != null) hudOpacitySlider.active = hudOn;
    }

    @Override
    public void tick() {
        super.tick();
        syncDynamicState();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (toggleKey != null && toggleKey.matches(InputConstants.getKey(event))) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Keep the live world visible behind the compact panel; never blur or pause gameplay.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        AiCoreConfig cfg = controller.config();
        AiCoreGuiController.LiveSnapshot snap = controller.snapshot();

        // Main panel backdrop & border.
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, COLOR_PANEL_BG);
        graphics.outline(panelX, panelY, panelW, panelH, COLOR_PANEL_BORDER);

        int innerX = panelX + 8;
        int innerW = panelW - 16;

        // Title + master autonomy indicator.
        String titleLine = "Minecraft AI Core  [" + (cfg.autonomyEnabled() ? "ON" : "OFF") + "]";
        graphics.text(font, titleLine, innerX, panelY + 10,
                snap.hold() == ControlManager.HumanHold.EMERGENCY_STOP ? COLOR_DANGER
                        : cfg.autonomyEnabled() ? COLOR_TITLE : COLOR_WARN);

        // Live status summary strip.
        int stripY = panelY + 26;
        graphics.fill(innerX, stripY, innerX + innerW, stripY + 24, COLOR_SECTION_BG);
        graphics.outline(innerX, stripY, innerW, 24, 0xFF2B4154);

        String missionLine = trimToWidth("Mission: " + snap.missionSummary(), innerW - 118);
        graphics.text(font, missionLine, innerX + 4, stripY + 3,
                snap.activeTaskId() != null || snap.c4SequenceActive() ? COLOR_OK : COLOR_TEXT);

        String ownerBadge = "Owner: " + snap.owner()
                + (snap.hold() == ControlManager.HumanHold.NONE ? "" : " [" + snap.hold() + "]");
        int ownerColor = snap.hold() == ControlManager.HumanHold.EMERGENCY_STOP ? COLOR_DANGER
                : snap.hold() == ControlManager.HumanHold.CANCELLED ? COLOR_WARN
                : snap.owner().name().equals("GUARD") ? COLOR_WARN
                : snap.owner().name().equals("AGENT") ? COLOR_OK : COLOR_MUTED;
        graphics.text(font, ownerBadge, innerX + innerW - 4 - font.width(ownerBadge), stripY + 3, ownerColor);

        String homeStr = snap.homeCoords() == null
                ? "Not set"
                : snap.homeCoords() + (snap.atHome() ? " (here)" : snap.homeVerified() ? " (safe)" : " (unsafe)");
        String guardStr = !cfg.survivalGuardEnabled() && snap.guardMode() == CoreEngine.GuardMode.NONE
                ? "CRITICAL ONLY"
                : snap.guardMode() == CoreEngine.GuardMode.NONE ? "Standby"
                        : snap.guardMode() + ":" + snap.guardAction();
        String line2 = trimToWidth("Home: " + homeStr + " | Guard: " + guardStr
                + " | Ready: " + (snap.autonomousReady() ? "YES" : "NO"), innerW - 8);
        graphics.text(font, line2, innerX + 4, stripY + 13, COLOR_MUTED);

        // Render widgets on top of panel background.
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        // Mode/tab supplementary live diagnostics.
        if (cfg.uiMode() == AiCoreConfig.UiMode.ADVANCED) {
            int bodyY = panelY + 98;
            if (activeTab == AdvancedTab.AUTONOMY) {
                int noteY = bodyY + 86;
                String bridgeNote = "Bridge E-Stop: " + (snap.bridgeEstopAvailable() ? "AVAILABLE" : "UNAVAILABLE")
                        + " | Scope: " + snap.baritoneScopeOwner()
                        + " | Live allowSprint: " + snap.baritoneLiveAllowSprint();
                graphics.text(font, trimToWidth(bridgeNote, innerW), innerX, noteY, COLOR_MUTED);
            } else if (activeTab == AdvancedTab.DIAGNOSTICS) {
                renderDiagnosticsPanel(graphics, snap, innerX, bodyY, innerW);
            }
        }

        // Footer feedback line.
        int footerY = panelY + panelH - 13;
        String footer = !feedbackMessage.isBlank()
                ? feedbackMessage
                : snap.hold() == ControlManager.HumanHold.EMERGENCY_STOP
                        ? "Emergency stop latched. Release F8 and press F9 or click Release."
                        : "Live changes apply safely and persist to config/mcaicore.properties";
        int footerColor = feedbackError ? COLOR_DANGER
                : !feedbackMessage.isBlank() ? COLOR_OK : COLOR_MUTED;
        graphics.text(font, trimToWidth(footer, innerW), innerX, footerY, footerColor);
    }

    private void renderDiagnosticsPanel(GuiGraphicsExtractor graphics, AiCoreGuiController.LiveSnapshot snap,
                                        int x, int y, int w) {
        graphics.fill(x, y, x + w, y + 76, COLOR_SECTION_BG);
        graphics.outline(x, y, w, 76, 0xFF2B4154);

        var load = controller.configLoadResult();
        String cfgStatus = load == null ? "UNKNOWN" : load.status().name()
                + (load.recoveredKeys().isEmpty() ? "" : " [" + String.join(",", load.recoveredKeys()) + "]");
        String latestTrace = snap.recentTrace().isEmpty() ? "none" : snap.recentTrace().getLast();

        String[] lines = {
                "Control: owner=" + snap.owner() + " hold=" + snap.hold() + " epoch=" + snap.controlEpoch()
                        + " status=" + snap.engineStatus(),
                "Guard: mode=" + snap.guardMode() + " act=" + snap.guardAction() + " reason=" + snap.guardReason()
                        + " airLatch=" + snap.seekAirLatch() + " threat=" + snap.threatPresent(),
                snap.universalGoalSummary() != null && !snap.universalGoalSummary().isBlank()
                        ? "Mission: " + snap.universalGoalSummary()
                        : "Mission: phase=" + snap.c4Phase() + " task=" + (snap.activeTaskId() == null ? "none" : snap.activeTaskId())
                                + " prog=" + snap.progressConfirmed() + "/" + snap.progressTarget(),
                "Sequence: active=" + snap.c4SequenceActive() + " queued=" + snap.c4SequenceQueued()
                        + " total=" + snap.c4SessionConfirmedTotal()
                        + " lastRej=" + (snap.lastStartRejection() == null ? "NONE" : snap.lastStartRejection()),
                "Input: win=" + snap.windowActive() + " inReady=" + snap.inputReady()
                        + " human=" + snap.humanInputReady() + " auto=" + snap.autonomousReady()
                        + " autoScr=" + snap.autonomousScreen() + " paused=" + snap.paused(),
                "Nav/Bridge: bridgeEstop=" + snap.bridgeEstopAvailable() + " cap=" + snap.connectionCapability()
                        + " path=" + snap.baritonePathing() + " goal=" + snap.baritoneGoalActive()
                        + " scope=" + snap.baritoneScopeOwner() + " sprint=" + snap.baritoneLiveAllowSprint(),
                "Config: v" + AiCoreConfig.CURRENT_VERSION + " " + cfgStatus
                        + (snap.knowledgeSummary() == null || snap.knowledgeSummary().isBlank()
                                ? " | Trace: " + latestTrace : " | " + snap.knowledgeSummary())
        };

        int ly = y + 3;
        for (String line : lines) {
            graphics.text(font, trimToWidth(line, w - 8), x + 4, ly, COLOR_TEXT);
            ly += 10;
        }

        String pathNote = load != null && load.filePath() != null
                ? "File: " + load.filePath().getFileName()
                : "File: " + AiCoreConfig.FILE_NAME;
        graphics.text(font, trimToWidth(pathNote, w - 136), x + 134, y + 85, COLOR_MUTED);
    }

    private String trimToWidth(String text, int maxWidth) {
        if (text == null || maxWidth <= 12) return "";
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "...";
        int limit = maxWidth - font.width(ellipsis);
        String trimmed = font.plainSubstrByWidth(text, Math.max(0, limit));
        return trimmed + ellipsis;
    }

    private static final class IntRangeSlider extends AbstractSliderButton {
        private final String prefix;
        private final String suffix;
        private final int min;
        private final int max;
        private final IntConsumer onChange;
        private int currentValue;

        IntRangeSlider(int x, int y, int width, int height, String prefix, String suffix,
                       int min, int max, int initial, IntConsumer onChange) {
            super(x, y, width, height, Component.empty(), toRatio(initial, min, max));
            this.prefix = prefix;
            this.suffix = suffix;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            this.currentValue = Math.clamp(initial, min, max);
            updateMessage();
        }

        private static double toRatio(int value, int min, int max) {
            if (max <= min) return 0.0;
            return (double) (Math.clamp(value, min, max) - min) / (double) (max - min);
        }

        private int fromRatio() {
            return (int) Math.round(min + value * (max - min));
        }

        @Override
        protected void updateMessage() {
            int shown = fromRatio();
            setMessage(Component.literal(prefix + shown + suffix));
        }

        @Override
        protected void applyValue() {
            int next = fromRatio();
            if (next != currentValue) {
                currentValue = next;
                onChange.accept(next);
            }
        }
    }
}
