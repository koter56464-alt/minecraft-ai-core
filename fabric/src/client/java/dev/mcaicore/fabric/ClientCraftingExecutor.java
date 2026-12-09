package dev.mcaicore.fabric;

import dev.mcaicore.autonomy.ItemRecipe;
import dev.mcaicore.autonomy.RecipeCatalog;
import dev.mcaicore.autonomy.UniversalGoalMission.StepTickResult;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Paper-compatible client-side vanilla container crafting & crafting-table placement executor.
 *
 * <p>Uses exclusively vanilla {@link net.minecraft.client.multiplayer.MultiPlayerGameMode#handleContainerInput}
 * and {@code useItemOn}, paces container actions across ticks, verifies output through observed
 * inventory counts, and cleans up crafting grids cleanly on completion or interruption.
 */
final class ClientCraftingExecutor {
    private static final int STEP_TIMEOUT_TICKS = 160;

    private enum CraftPhase {
        OPEN_TABLE,
        CLEAR_CARRIED,
        CLEAR_GRID,
        PICK_INGREDIENT,
        PLACE_ONE_IN_GRID,
        RETURN_REMAINDER,
        WAIT_RESULT,
        TAKE_RESULT,
        CLEANUP_AND_VERIFY
    }

    private final Minecraft client;
    private final Logger log;

    private ItemRecipe activeRecipe;
    private int craftsRemaining;
    private int expectedMinOutput;
    private BlockPos tablePos;
    private CraftPhase phase;
    private int gridCursor;
    private int sourceMenuSlot = -1;
    private int ticksInPhase;
    private long startTick;

    ClientCraftingExecutor(Minecraft client, Logger log) {
        this.client = Objects.requireNonNull(client, "client");
        this.log = Objects.requireNonNull(log, "log");
    }

    void beginCraft(ItemRecipe recipe, int targetOutputAmount, BlockPos craftingTablePos, long tick) {
        this.activeRecipe = Objects.requireNonNull(recipe, "recipe");
        this.craftsRemaining = Math.max(1, (targetOutputAmount + recipe.outputCount() - 1) / recipe.outputCount());
        this.expectedMinOutput = countItemInInventory(recipe.outputItem()) + targetOutputAmount;
        this.tablePos = craftingTablePos == null ? null : craftingTablePos.immutable();
        this.phase = recipe.requiresCraftingTable() ? CraftPhase.OPEN_TABLE : CraftPhase.CLEAR_CARRIED;
        this.gridCursor = 0;
        this.sourceMenuSlot = -1;
        this.ticksInPhase = 0;
        this.startTick = tick;
    }

    void stop() {
        if (client.player != null && client.gameMode != null) {
            try {
                AbstractContainerMenu menu = client.player.containerMenu;
                if (menu instanceof CraftingMenu) {
                    client.player.closeContainer();
                    if (client.gui != null && client.gui.screen() != null) {
                        client.gui.setScreen(null);
                    }
                } else if (menu instanceof InventoryMenu invMenu) {
                    if (!invMenu.getCarried().isEmpty()) {
                        int free = findFreeStorageSlot(invMenu, InventoryMenu.INV_SLOT_START, InventoryMenu.USE_ROW_SLOT_END);
                        if (free >= 0) {
                            client.gameMode.handleContainerInput(invMenu.containerId, free, 0, ContainerInput.PICKUP, client.player);
                        }
                    }
                    for (int s = InventoryMenu.CRAFT_SLOT_START; s < InventoryMenu.CRAFT_SLOT_END; s++) {
                        if (!invMenu.getSlot(s).getItem().isEmpty()) {
                            client.gameMode.handleContainerInput(invMenu.containerId, s, 0, ContainerInput.QUICK_MOVE, client.player);
                        }
                    }
                }
            } catch (RuntimeException ignored) { }
        }
        activeRecipe = null;
        phase = null;
        sourceMenuSlot = -1;
    }

    StepTickResult tickCraft(long tick) {
        if (activeRecipe == null || client.player == null || client.gameMode == null || client.level == null) {
            return StepTickResult.failed("CRAFT_ENV_UNAVAILABLE");
        }
        if (tick - startTick > STEP_TIMEOUT_TICKS) {
            stop();
            return StepTickResult.replan("CRAFT_TIMEOUT");
        }
        ticksInPhase++;

        if (activeRecipe.requiresCraftingTable()) {
            if (phase == CraftPhase.OPEN_TABLE) {
                if (tablePos == null || !client.level.getBlockState(tablePos).is(Blocks.CRAFTING_TABLE)) {
                    stop();
                    return StepTickResult.replan("CRAFTING_TABLE_MISSING");
                }
                if (client.player.containerMenu instanceof CraftingMenu) {
                    phase = CraftPhase.CLEAR_CARRIED;
                    ticksInPhase = 0;
                    return StepTickResult.RUNNING;
                }
                if (ticksInPhase == 1 || ticksInPhase % 10 == 0) {
                    Vec3 hitPos = Vec3.atCenterOf(tablePos);
                    var hit = new BlockHitResult(hitPos, Direction.UP, tablePos, false);
                    client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
                }
                if (ticksInPhase > 30) {
                    stop();
                    return StepTickResult.replan("CRAFTING_TABLE_OPEN_TIMEOUT");
                }
                return StepTickResult.RUNNING;
            }
            if (!(client.player.containerMenu instanceof CraftingMenu)) {
                stop();
                return StepTickResult.replan("CRAFTING_MENU_CLOSED");
            }
        }

        AbstractContainerMenu menu = activeRecipe.requiresCraftingTable()
                ? client.player.containerMenu
                : client.player.inventoryMenu;
        int craftStart = activeRecipe.requiresCraftingTable() ? 1 : InventoryMenu.CRAFT_SLOT_START;
        int craftCount = activeRecipe.requiresCraftingTable() ? 9 : InventoryMenu.CRAFT_SLOT_COUNT;
        int invStart = activeRecipe.requiresCraftingTable() ? 10 : InventoryMenu.INV_SLOT_START;
        int invEnd = activeRecipe.requiresCraftingTable() ? 46 : InventoryMenu.USE_ROW_SLOT_END;
        int resultSlot = 0;

        switch (phase) {
            case CLEAR_CARRIED -> {
                if (!menu.getCarried().isEmpty()) {
                    int free = findFreeStorageSlot(menu, invStart, invEnd);
                    if (free < 0) return StepTickResult.failed("INVENTORY_FULL_FOR_CRAFT");
                    click(menu, free, 0, ContainerInput.PICKUP);
                    return StepTickResult.RUNNING;
                }
                phase = CraftPhase.CLEAR_GRID;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case CLEAR_GRID -> {
                for (int i = 0; i < craftCount; i++) {
                    if (!menu.getSlot(craftStart + i).getItem().isEmpty()) {
                        click(menu, craftStart + i, 0, ContainerInput.QUICK_MOVE);
                        return StepTickResult.RUNNING;
                    }
                }
                gridCursor = 0;
                phase = CraftPhase.PICK_INGREDIENT;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case PICK_INGREDIENT -> {
                while (gridCursor < craftCount && activeRecipe.slots().get(gridCursor) == null) {
                    gridCursor++;
                }
                if (gridCursor >= craftCount) {
                    phase = CraftPhase.WAIT_RESULT;
                    ticksInPhase = 0;
                    return StepTickResult.RUNNING;
                }
                String neededItem = activeRecipe.slots().get(gridCursor);
                int slot = findItemSlot(menu, invStart, invEnd, neededItem);
                if (slot < 0) {
                    stop();
                    return StepTickResult.replan("MISSING_INGREDIENT:" + neededItem);
                }
                sourceMenuSlot = slot;
                click(menu, slot, 0, ContainerInput.PICKUP);
                phase = CraftPhase.PLACE_ONE_IN_GRID;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case PLACE_ONE_IN_GRID -> {
                if (menu.getCarried().isEmpty()) {
                    phase = CraftPhase.PICK_INGREDIENT;
                    return StepTickResult.RUNNING;
                }
                // Right-click places exactly 1 item from carried stack into the target crafting slot.
                click(menu, craftStart + gridCursor, 1, ContainerInput.PICKUP);
                phase = CraftPhase.RETURN_REMAINDER;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case RETURN_REMAINDER -> {
                if (!menu.getCarried().isEmpty()) {
                    int returnSlot = sourceMenuSlot >= 0 ? sourceMenuSlot : findFreeStorageSlot(menu, invStart, invEnd);
                    if (returnSlot < 0) return StepTickResult.failed("INVENTORY_FULL_FOR_CRAFT");
                    click(menu, returnSlot, 0, ContainerInput.PICKUP);
                }
                sourceMenuSlot = -1;
                gridCursor++;
                phase = CraftPhase.PICK_INGREDIENT;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case WAIT_RESULT -> {
                ItemStack res = menu.getSlot(resultSlot).getItem();
                if (!res.isEmpty() && itemIdOf(res).equals(activeRecipe.outputItem())) {
                    phase = CraftPhase.TAKE_RESULT;
                    ticksInPhase = 0;
                    return StepTickResult.RUNNING;
                }
                if (ticksInPhase > 15) {
                    stop();
                    return StepTickResult.replan("CRAFT_RESULT_NOT_READY");
                }
                return StepTickResult.RUNNING;
            }
            case TAKE_RESULT -> {
                ItemStack res = menu.getSlot(resultSlot).getItem();
                if (!res.isEmpty()) {
                    click(menu, resultSlot, 0, ContainerInput.QUICK_MOVE);
                    craftsRemaining--;
                }
                phase = CraftPhase.CLEANUP_AND_VERIFY;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            case CLEANUP_AND_VERIFY -> {
                // Verify grid is empty before either starting the next craft or finishing.
                for (int i = 0; i < craftCount; i++) {
                    if (!menu.getSlot(craftStart + i).getItem().isEmpty()) {
                        click(menu, craftStart + i, 0, ContainerInput.QUICK_MOVE);
                        return StepTickResult.RUNNING;
                    }
                }
                int observed = countItemInInventory(activeRecipe.outputItem());
                if (craftsRemaining <= 0 || observed >= expectedMinOutput) {
                    log.info("MCAICORE autonomy_craft_complete item={} observedCount={} expectedMin={}",
                            activeRecipe.outputItem(), observed, expectedMinOutput);
                    stop();
                    return StepTickResult.COMPLETED;
                }
                gridCursor = 0;
                phase = CraftPhase.PICK_INGREDIENT;
                ticksInPhase = 0;
                return StepTickResult.RUNNING;
            }
            default -> {
                return StepTickResult.RUNNING;
            }
        }
    }

    /**
     * Moves an item matching {@code itemId} into a hotbar slot (preferring existing hotbar slot)
     * using vanilla {@link ContainerInput#SWAP} when needed, and selects it.
     * Returns selected hotbar slot (0..8) or -1 if absent.
     */
    int selectOrSwapToHotbar(String itemId, int preferredHotbarSlot) {
        if (client.player == null || client.gameMode == null) return -1;
        var inv = client.player.getInventory();
        for (int s = 0; s < 9; s++) {
            if (itemId.equals(itemIdOf(inv.getItem(s)))) {
                inv.setSelectedSlot(s);
                return s;
            }
        }
        int invMenuSlot = findItemSlot(client.player.inventoryMenu,
                InventoryMenu.INV_SLOT_START, InventoryMenu.INV_SLOT_END, itemId);
        if (invMenuSlot < 0) return -1;
        int targetHotbar = chooseNonEssentialHotbarSlot(preferredHotbarSlot);
        client.gameMode.handleContainerInput(
                client.player.inventoryMenu.containerId, invMenuSlot, targetHotbar,
                ContainerInput.SWAP, client.player);
        inv.setSelectedSlot(targetHotbar);
        return targetHotbar;
    }

    /** Attempts to place a crafting table from inventory onto {@code floorPos.above()}. */
    boolean placeCraftingTableAt(BlockPos placePos) {
        if (client.player == null || client.level == null || client.gameMode == null) return false;
        if (client.level.getBlockState(placePos).is(Blocks.CRAFTING_TABLE)) return true;
        int slot = selectOrSwapToHotbar(RecipeCatalog.CRAFTING_TABLE, 7);
        if (slot < 0) return false;
        BlockPos floor = placePos.below();
        Vec3 hitVec = new Vec3(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
        var hit = new BlockHitResult(hitVec, Direction.UP, floor, false);
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
        return client.level.getBlockState(placePos).is(Blocks.CRAFTING_TABLE);
    }

    private int chooseNonEssentialHotbarSlot(int preferred) {
        var inv = client.player.getInventory();
        for (int s = 0; s < 9; s++) {
            if (inv.getItem(s).isEmpty()) return s;
        }
        int clamped = Math.clamp(preferred, 0, 8);
        if (!inv.getItem(clamped).isDamageableItem()) return clamped;
        for (int s = 8; s >= 0; s--) {
            if (!inv.getItem(s).isDamageableItem()) return s;
        }
        return clamped;
    }

    private void click(AbstractContainerMenu menu, int slot, int button, ContainerInput input) {
        client.gameMode.handleContainerInput(menu.containerId, slot, button, input, client.player);
    }

    private int findItemSlot(AbstractContainerMenu menu, int startInclusive, int endExclusive, String itemId) {
        for (int i = startInclusive; i < endExclusive && i < menu.slots.size(); i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            if (!stack.isEmpty() && itemId.equals(itemIdOf(stack))) return i;
        }
        return -1;
    }

    private int findFreeStorageSlot(AbstractContainerMenu menu, int startInclusive, int endExclusive) {
        for (int i = startInclusive; i < endExclusive && i < menu.slots.size(); i++) {
            if (menu.getSlot(i).getItem().isEmpty()) return i;
        }
        return -1;
    }

    int countItemInInventory(String itemId) {
        if (client.player == null || itemId == null) return 0;
        var inv = client.player.getInventory();
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && itemId.equals(itemIdOf(s))) total += s.getCount();
        }
        return total;
    }

    static String itemIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
