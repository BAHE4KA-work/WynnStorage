package com.wynnmestorage.builds;

import com.wynnmestorage.builds.BuildEquipPlanner.EquipStep;
import com.wynnmestorage.builds.BuildEquipPlanner.StepKind;
import com.wynnmestorage.builds.BuildGearMatcher.CandidateItem;
import com.wynnmestorage.builds.BuildGearMatcher.Status;
import com.wynnmestorage.config.ModConfig;
import com.wynnmestorage.guided.GuidedOverlayRenderer;
import com.wynnmestorage.model.ItemClassifier;
import com.wynnmestorage.model.ItemMetadata;
import com.wynnmestorage.ui.BuildEquipScreen;
import com.wynnmestorage.util.Loc;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Coordinates both 100% manual Guided Mode (over vanilla {@link InventoryScreen}) and
 * optional Auto Mode (randomized human-like clicks on {@link InventoryMenu}) for
 * equipping a Wynntils {@link BuildLoadout}, unequipping current gear, and chaining
 * with Wynntils's Skill Points / Full Build loader.
 */
public final class BuildEquipController {
    public enum Mode {
        IDLE,
        AUTO_EQUIP,
        AUTO_UNEQUIP,
        WAITING_WYNNTILS,
        GUIDED_EQUIP,
        GUIDED_UNEQUIP
    }

    public record GuidedInventoryGuidance(
            boolean completed,
            boolean isWarning,
            int targetMenuSlot,
            String shortBadge,
            int highlightColor,
            String headerText,
            String instructionText) {}

    private static final BuildEquipController INSTANCE = new BuildEquipController();
    private static final int MAX_AUTO_STEPS = 48;

    private Mode mode = Mode.IDLE;
    private BuildLoadout activeBuild = null;
    private int pendingTargetSlot = -1;
    private int pendingReturnSlot = -1;
    private final Set<GearSlot> skippedSlots = EnumSet.noneOf(GearSlot.class);
    private boolean didRetryPass = false;

    // Auto-mode timing & verification state
    private long nextAllowedClickMs = 0L;
    private int stepsExecuted = 0;
    private GearSlot lastAttemptedGearSlot = null;
    private int lastClickedSlot = -1;
    private boolean awaitingVerify = false;
    private long verifyReadyAtMs = 0L;
    private int rejectedCount = 0;

    // Guided completion & return state
    private long guidedCompletedAtMs = 0L;
    private boolean returnToBuildsOnFinish = false;
    private String returnBuildName = null;
    private Runnable onAutoCompleteCallback = null;

    // Waiting for Wynntils callback state
    private long wynntilsStartedAtMs = 0L;
    private boolean pendingEquipAfterWynntils = false;

    // Status line for UI
    private String statusMessage = "";
    private boolean statusIsError = false;

    private BuildEquipController() {}

    public static BuildEquipController get() {
        return INSTANCE;
    }

    public Mode mode() {
        return mode;
    }

    public boolean isBusy() {
        return mode == Mode.AUTO_EQUIP || mode == Mode.AUTO_UNEQUIP || mode == Mode.WAITING_WYNNTILS;
    }

    public boolean isGuidedActive() {
        return mode == Mode.GUIDED_EQUIP || mode == Mode.GUIDED_UNEQUIP;
    }

    public boolean isActive() {
        return mode != Mode.IDLE;
    }

    public BuildLoadout activeBuild() {
        return activeBuild;
    }

    public String statusMessage() {
        return statusMessage;
    }

    public boolean isStatusError() {
        return statusIsError;
    }

    public void setStatus(String msg, boolean error) {
        this.statusMessage = msg == null ? "" : msg;
        this.statusIsError = error;
    }

    public void cancel(String reason) {
        this.mode = Mode.IDLE;
        this.activeBuild = null;
        this.pendingTargetSlot = -1;
        this.pendingReturnSlot = -1;
        this.skippedSlots.clear();
        this.didRetryPass = false;
        this.awaitingVerify = false;
        this.lastAttemptedGearSlot = null;
        this.lastClickedSlot = -1;
        this.rejectedCount = 0;
        this.guidedCompletedAtMs = 0L;
        this.pendingEquipAfterWynntils = false;
        this.onAutoCompleteCallback = null;
        GuidedOverlayRenderer.resetCursorState();
        if (reason != null && !reason.isEmpty()) {
            setStatus(reason, false);
        }
    }

    /**
     * Starts equipping {@code build} from player inventory.
     * In safe default mode ({@code manualGuidedMode == true}), opens vanilla {@link InventoryScreen}
     * with pulsing step-by-step highlights; in auto mode, executes randomized clicks on {@link InventoryMenu}.
     */
    public void startEquip(BuildLoadout build, boolean returnToBuildsAfter, Runnable onAutoComplete) {
        Minecraft mc = Minecraft.getInstance();
        if (build == null || mc.player == null) {
            return;
        }
        cancel(null);
        this.activeBuild = build;
        this.returnToBuildsOnFinish = returnToBuildsAfter;
        this.returnBuildName = build.name();
        this.onAutoCompleteCallback = onAutoComplete;

        if (ModConfig.get().manualGuidedMode) {
            this.mode = Mode.GUIDED_EQUIP;
            setStatus(
                    Loc.trOr("wynnmestorage.builds.status.guide_equip_start", "Equip guide started: %s", build.name()),
                    false);
            // Open player InventoryScreen so user can click armor & accessory slots manually
            if (!(mc.gui.screen() instanceof InventoryScreen)) {
                mc.gui.setScreen(new InventoryScreen(mc.player));
            }
            return;
        }

        // Auto mode
        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.builds.status.close_container_first",
                            "Close bank/container first to equip armor slots"),
                    true);
            return;
        }
        if (!mc.player.inventoryMenu.getCarried().isEmpty()) {
            setStatus(Loc.trOr("wynnmestorage.status.clear_cursor", "Clear the item on your cursor first!"), true);
            return;
        }

        this.mode = Mode.AUTO_EQUIP;
        this.stepsExecuted = 0;
        this.nextAllowedClickMs = System.currentTimeMillis();
        setStatus(Loc.trOr("wynnmestorage.builds.status.equipping", "Equipping build: %s...", build.name()), false);
    }

    /**
     * Starts unequipping all currently worn armor & accessories into free main inventory slots.
     */
    public void startUnequip(boolean returnToBuildsAfter, String returnBuildName, Runnable onAutoComplete) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        cancel(null);
        this.returnToBuildsOnFinish = returnToBuildsAfter;
        this.returnBuildName = returnBuildName;
        this.onAutoCompleteCallback = onAutoComplete;

        if (ModConfig.get().manualGuidedMode) {
            this.mode = Mode.GUIDED_UNEQUIP;
            setStatus(
                    Loc.trOr("wynnmestorage.builds.status.guide_unequip_start", "Unequip guide started"), false);
            if (!(mc.gui.screen() instanceof InventoryScreen)) {
                mc.gui.setScreen(new InventoryScreen(mc.player));
            }
            return;
        }

        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            setStatus(
                    Loc.trOr(
                            "wynnmestorage.builds.status.close_container_first",
                            "Close bank/container first to unequip armor slots"),
                    true);
            return;
        }
        if (!mc.player.inventoryMenu.getCarried().isEmpty()) {
            setStatus(Loc.trOr("wynnmestorage.status.clear_cursor", "Clear the item on your cursor first!"), true);
            return;
        }

        this.mode = Mode.AUTO_UNEQUIP;
        this.stepsExecuted = 0;
        this.nextAllowedClickMs = System.currentTimeMillis();
        setStatus(Loc.trOr("wynnmestorage.builds.status.unequipping", "Unequipping current armor & accessories..."), false);
    }

    /**
     * Runs Wynntils's full loadout (Ability Tree / Aspects / Skill Points) and then automatically
     * launches gear equip (in Guided or Auto mode according to user settings) once Wynntils finishes!
     */
    public void startFullSyncedSwitch(BuildLoadout build, boolean skillPointsOnly) {
        Minecraft mc = Minecraft.getInstance();
        if (build == null || mc.player == null) {
            return;
        }
        if (!WynntilsBuildSync.get().isWynntilsLive()) {
            startEquip(build, true, null);
            return;
        }
        cancel(null);
        this.activeBuild = build;
        this.returnToBuildsOnFinish = true;
        this.returnBuildName = build.name();
        this.mode = Mode.WAITING_WYNNTILS;
        this.wynntilsStartedAtMs = System.currentTimeMillis();
        this.pendingEquipAfterWynntils = true;

        Runnable afterWynntils = () -> mc.execute(() -> {
            if (mode != Mode.WAITING_WYNNTILS || !pendingEquipAfterWynntils) {
                return;
            }
            pendingEquipAfterWynntils = false;
            BuildLoadout target = activeBuild;
            if (target != null) {
                startEquip(target, true, null);
            }
        });

        boolean launched = skillPointsOnly
                ? WynntilsBuildSync.get()
                        .triggerWynntilsSkillPoints(
                                build.name(),
                                msg -> setStatus(msg, false),
                                err -> mc.execute(() -> {
                                    cancel(null);
                                    setStatus(
                                            Loc.trOr("wynnmestorage.builds.status.wynntils_err", "Wynntils: %s", err),
                                            true);
                                }),
                                afterWynntils)
                : WynntilsBuildSync.get()
                        .triggerWynntilsFullBuild(
                                build,
                                msg -> setStatus(msg, false),
                                err -> mc.execute(() -> {
                                    cancel(null);
                                    setStatus(
                                            Loc.trOr("wynnmestorage.builds.status.wynntils_err", "Wynntils: %s", err),
                                            true);
                                }),
                                afterWynntils);
        if (!launched) {
            cancel(Loc.trOr("wynnmestorage.builds.err.no_wynntils", "Wynntils is not loaded"));
        }
    }

    /**
     * Evaluates the live next guided step when {@link InventoryScreen} is open.
     */
    public GuidedInventoryGuidance evaluateGuidedStep(InventoryMenu menu) {
        if (!isGuidedActive() || menu == null) {
            return null;
        }
        int weaponHotbar = ModConfig.get().buildWeaponHotbarSlot;
        List<CandidateItem> cands = snapshotInventoryCandidates(menu);
        Set<Integer> emptyMain = new HashSet<>();
        Set<Integer> emptyHotbar = new HashSet<>();
        BuildEquipPlanner.collectEmptySlots(menu, emptyMain, emptyHotbar);
        CandidateItem carried = candidateFromCarried(menu.getCarried());

        EquipStep step = mode == Mode.GUIDED_EQUIP
                ? BuildEquipPlanner.planNextEquipStep(
                        activeBuild,
                        weaponHotbar,
                        cands,
                        emptyMain,
                        emptyHotbar,
                        carried,
                        pendingTargetSlot,
                        pendingReturnSlot,
                        skippedSlots)
                : BuildEquipPlanner.planNextUnequipStep(cands, emptyMain, carried);

        // Remember target/return hints only when cursor is empty and about to lift an item
        if (carried == null && step.kind() == StepKind.CLICK_SLOT) {
            pendingTargetSlot = step.nextPendingTarget();
            pendingReturnSlot = step.nextPendingReturn();
        } else if (carried != null && step.kind() == StepKind.CLICK_SLOT) {
            // Keep pendingReturnSlot updated if placing onto equip slot
            if (step.nextPendingReturn() != -1) {
                pendingReturnSlot = step.nextPendingReturn();
            }
        }

        String header = mode == Mode.GUIDED_EQUIP
                ? Loc.trOr(
                        "wynnmestorage.builds.guide.equip_header",
                        "Equip guide: %s",
                        activeBuild == null ? "" : activeBuild.name())
                : Loc.trOr("wynnmestorage.builds.guide.unequip_header", "Unequip gear guide");

        return switch (step.kind()) {
            case DONE -> new GuidedInventoryGuidance(
                    true,
                    false,
                    -1,
                    "✓",
                    0xFF55C965,
                    header,
                    Loc.trOr(step.reasonKey(), step.fallbackMessage()));
            case BLOCKED -> new GuidedInventoryGuidance(
                    true,
                    true,
                    -1,
                    "!",
                    0xFFFF6B5B,
                    header,
                    Loc.trOr(step.reasonKey(), step.fallbackMessage(), step.itemName()));
            case CLICK_SLOT -> {
                String instr = formatStepInstruction(step);
                int color = step.activeGearSlot() != null ? 0xFF55C965 : 0xFFF0B443;
                yield new GuidedInventoryGuidance(
                        false,
                        false,
                        step.targetMenuSlot(),
                        Loc.trOr("wynnmestorage.guide.badge.lmb", "LMB"),
                        color,
                        header,
                        instr);
            }
        };
    }

    public void onClientTick(Minecraft mc) {
        if (mode == Mode.IDLE) {
            return;
        }
        if (mc.player == null || mc.gameMode == null) {
            cancel(null);
            return;
        }
        long now = System.currentTimeMillis();

        // Safety timeout for Wynntils scripted query
        if (mode == Mode.WAITING_WYNNTILS) {
            if (now - wynntilsStartedAtMs > 25000L) {
                cancel(Loc.trOr("wynnmestorage.builds.status.wynntils_timeout", "Wynntils loadout timed out"));
            }
            return;
        }

        // Guided mode auto-complete check when InventoryScreen is open
        if (isGuidedActive()) {
            if (mc.gui.screen() instanceof InventoryScreen invScr) {
                GuidedInventoryGuidance g = evaluateGuidedStep(invScr.getMenu());
                if (g != null && g.completed()) {
                    if (guidedCompletedAtMs == 0L) {
                        guidedCompletedAtMs = now;
                        GuidedOverlayRenderer.resetCursorState();
                    } else if (now - guidedCompletedAtMs >= 450L) {
                        String doneMsg = g.instructionText();
                        boolean warn = g.isWarning();
                        boolean ret = returnToBuildsOnFinish;
                        String retName = returnBuildName;
                        cancel(null);
                        setStatus(doneMsg, warn);
                        if (ret) {
                            mc.gui.setScreen(new BuildEquipScreen(null, retName));
                        }
                    }
                } else {
                    guidedCompletedAtMs = 0L;
                }
            } else {
                // User closed InventoryScreen manually -> end guide cleanly
                cancel(Loc.trOr("wynnmestorage.builds.status.guide_cancelled", "Equip guide closed"));
            }
            return;
        }

        // Auto mode (AUTO_EQUIP / AUTO_UNEQUIP)
        if (ModConfig.get().manualGuidedMode) {
            cancel(null);
            return;
        }
        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            cancel(Loc.trOr(
                    "wynnmestorage.builds.status.interrupted_container", "Auto-equip stopped: container opened"));
            return;
        }

        tickAutoInventory(mc, now);
    }

    private void tickAutoInventory(Minecraft mc, long now) {
        InventoryMenu menu = mc.player.inventoryMenu;

        // 1. Settle & verify previous equip click (detect Wynncraft SP requirement rejection!)
        if (awaitingVerify) {
            if (now < verifyReadyAtMs) {
                return;
            }
            awaitingVerify = false;
            if (mode == Mode.AUTO_EQUIP && lastAttemptedGearSlot != null) {
                // If we tried placing an item into an armor/accessory slot and the SAME item is STILL on cursor,
                // Wynncraft rejected equipping it (usually due to Skill Point requirements)!
                ItemStack carried = menu.getCarried();
                if (!carried.isEmpty()) {
                    CandidateItem cc = candidateFromCarried(carried);
                    if (cc != null && matchesSlotLoose(activeBuild, lastAttemptedGearSlot, cc)) {
                        skippedSlots.add(lastAttemptedGearSlot);
                        rejectedCount++;
                        pendingTargetSlot = -1; // Force planner to drop it back into pendingReturnSlot!
                    }
                }
                lastAttemptedGearSlot = null;
            }
        }

        if (now < nextAllowedClickMs) {
            return;
        }

        if (stepsExecuted >= MAX_AUTO_STEPS) {
            finishAuto(Loc.trOr("wynnmestorage.builds.status.step_limit", "Auto-equip stopped (step limit)"), true);
            return;
        }

        int weaponHotbar = ModConfig.get().buildWeaponHotbarSlot;
        List<CandidateItem> cands = snapshotInventoryCandidates(menu);
        Set<Integer> emptyMain = new HashSet<>();
        Set<Integer> emptyHotbar = new HashSet<>();
        BuildEquipPlanner.collectEmptySlots(menu, emptyMain, emptyHotbar);
        CandidateItem carried = candidateFromCarried(menu.getCarried());

        EquipStep step = mode == Mode.AUTO_EQUIP
                ? BuildEquipPlanner.planNextEquipStep(
                        activeBuild,
                        weaponHotbar,
                        cands,
                        emptyMain,
                        emptyHotbar,
                        carried,
                        pendingTargetSlot,
                        pendingReturnSlot,
                        skippedSlots)
                : BuildEquipPlanner.planNextUnequipStep(cands, emptyMain, carried);

        if (step.kind() == StepKind.DONE) {
            // Retry pass once for any SP-rejected slots now that SP-boosting gear has been equipped!
            if (mode == Mode.AUTO_EQUIP && !skippedSlots.isEmpty() && !didRetryPass) {
                didRetryPass = true;
                skippedSlots.clear();
                rejectedCount = 0;
                return;
            }
            String doneMsg;
            boolean warn = false;
            if (mode == Mode.AUTO_EQUIP) {
                if (rejectedCount > 0) {
                    doneMsg = Loc.trOr(
                            "wynnmestorage.builds.status.equip_partial_sp",
                            "Equipped! %s piece(s) skipped (check Skill Points)",
                            rejectedCount);
                    warn = true;
                } else {
                    doneMsg = Loc.trOr(
                            "wynnmestorage.builds.status.equip_done",
                            "Build equipped: %s",
                            activeBuild == null ? "" : activeBuild.name());
                }
            } else {
                doneMsg = Loc.trOr("wynnmestorage.builds.status.unequip_done", "Armor & accessories unequipped");
            }
            finishAuto(doneMsg, warn);
            return;
        }

        if (step.kind() == StepKind.BLOCKED) {
            finishAuto(Loc.trOr(step.reasonKey(), step.fallbackMessage(), step.itemName()), true);
            return;
        }

        // Execute atomic LMB PICKUP click on InventoryMenu (containerId = 0)
        int slotToClick = step.targetMenuSlot();
        if (slotToClick < 5 || slotToClick >= menu.slots.size()) {
            finishAuto(Loc.trOr("wynnmestorage.builds.status.invalid_slot", "Invalid inventory slot"), true);
            return;
        }

        if (carried == null) {
            pendingTargetSlot = step.nextPendingTarget();
            pendingReturnSlot = step.nextPendingReturn();
            lastAttemptedGearSlot = null;
        } else {
            // Clicking target equip slot with carried item -> verify afterward
            if (step.activeGearSlot() != null) {
                lastAttemptedGearSlot = step.activeGearSlot();
            }
            if (step.nextPendingReturn() != -1) {
                pendingReturnSlot = step.nextPendingReturn();
            }
            pendingTargetSlot = -1;
        }

        mc.gameMode.handleContainerInput(
                menu.containerId, slotToClick, 0, ContainerInput.PICKUP, mc.player);
        lastClickedSlot = slotToClick;
        stepsExecuted++;

        long delay = randomizedActionDelayMs();
        nextAllowedClickMs = now + delay;
        if (lastAttemptedGearSlot != null) {
            awaitingVerify = true;
            verifyReadyAtMs = now + Math.max(delay, 120L);
        }

        setStatus(formatStepInstruction(step), false);
    }

    private void finishAuto(String message, boolean error) {
        Runnable cb = onAutoCompleteCallback;
        cancel(null);
        setStatus(message, error);
        if (cb != null) {
            cb.run();
        }
    }

    private static long randomizedActionDelayMs() {
        int base = ModConfig.get().actionClickDelayMs;
        int delta = Math.max(20, (int) Math.round(base * 0.30));
        return Math.max(60L, base + ThreadLocalRandom.current().nextInt(-delta, delta + 1));
    }

    private static String formatStepInstruction(EquipStep step) {
        if (step.activeGearSlot() != null) {
            return Loc.trOr(
                    step.reasonKey(),
                    step.fallbackMessage(),
                    step.itemName(),
                    step.activeGearSlot().displayName());
        }
        return Loc.trOr(step.reasonKey(), step.fallbackMessage(), step.itemName());
    }

    private static List<CandidateItem> snapshotInventoryCandidates(InventoryMenu menu) {
        List<CandidateItem> out = new ArrayList<>();
        WynntilsBuildSync sync = WynntilsBuildSync.get();
        for (int s = 5; s < Math.min(45, menu.slots.size()); s++) {
            if (GearSlot.isProtectedInventoryMenuSlot(s)) {
                continue;
            }
            ItemStack st = menu.getSlot(s).getItem();
            if (GearSlot.isEmptyWynncraftEquipSlot(st)) {
                continue;
            }
            ItemMetadata meta = ItemClassifier.classify(st);
            if (meta.protectedUiItem()) {
                continue;
            }
            out.add(new CandidateItem(
                    "inv:" + s,
                    Status.IN_INVENTORY,
                    s,
                    null,
                    -1,
                    -1,
                    meta.plainName(),
                    sync.encodeItemStack(st),
                    meta.category(),
                    BuildGearMatcher.computeSpRequirementSum(meta),
                    BuildGearMatcher.computeSpBonusSum(meta),
                    st));
        }
        return out;
    }

    private static CandidateItem candidateFromCarried(ItemStack carried) {
        if (GearSlot.isEmptyWynncraftEquipSlot(carried)) {
            return null;
        }
        ItemMetadata meta = ItemClassifier.classify(carried);
        return new CandidateItem(
                "cursor",
                Status.IN_INVENTORY,
                -1,
                null,
                -1,
                -1,
                meta.plainName(),
                WynntilsBuildSync.get().encodeItemStack(carried),
                meta.category(),
                BuildGearMatcher.computeSpRequirementSum(meta),
                BuildGearMatcher.computeSpBonusSum(meta),
                carried);
    }

    private static boolean matchesSlotLoose(BuildLoadout build, GearSlot slot, CandidateItem item) {
        if (build == null || slot == null || item == null) {
            return false;
        }
        BuildGearPiece target = build.piece(slot);
        if (target == null || target.isEmpty()) {
            return false;
        }
        if (target.hasEncoded() && !item.encoded().isEmpty() && target.encoded().equals(item.encoded())) {
            return true;
        }
        return !target.normalizedName().isEmpty() && target.normalizedName().equals(item.normalizedName());
    }
}
