package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.ingame.ControllerPlayerMovement;
import dev.isxander.controlify.impl.ingame.DualInput;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.lang.reflect.Field;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;

final class AnalogAutoSprintManager {
    private static final Field DUAL_INPUT2_FIELD = findField(DualInput.class, "input2");
    private static final Field SPRINT_TOGGLED_FIELD = findField(ControllerPlayerMovement.class, "sprintToggled");

    private static final GameplayQolMath.AnalogSprintState STATE = new GameplayQolMath.AnalogSprintState();

    private AnalogAutoSprintManager() {
    }

    private static Field findField(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            ControllerQolEntrypoint.LOGGER.warn("Could not reflect {}.{}", owner.getName(), name, e);
            return null;
        }
    }

    static void onClientTick(Minecraft mc) {
        if (mc == null || mc.player == null || mc.level == null) {
            STATE.resetAll();
            return;
        }
        ControlifyApi api = ControlifyApi.get();
        if (!api.currentInputMode().isController()) {
            STATE.resetTransientSprintOnly();
            return;
        }
        Optional<? extends Controller> optController = api.getCurrentController();
        if (optController.isEmpty() || MinecraftUtil.getScreen() != null) {
            // Preserve the player's chosen Sprint/Walk mode across inventory/map screens!
            STATE.resetTransientSprintOnly();
            return;
        }

        LocalPlayer player = mc.player;
        Controller controller = optController.get();

        // Neutralize Controlify's sticky sprintToggled latch so half-tilt walking never triggers hyper-sensitive sprint!
        clearStickyControlifySprintToggle(player);

        boolean togglePressed = false;
        if (ControllerQolActions.TOGGLE_SPRINT_MODE != null
                && ControllerQolActions.TOGGLE_SPRINT_MODE.on(controller).pulse().consumeAllPulses()) {
            togglePressed = true;
        }
        if (ControlifyActions.TOGGLE_SPRINT.on(controller).pulse().consumeAllPulses()) {
            togglePressed = true;
        }

        float forward = ControlifyActions.WALK_FORWARD.on(controller).continuous().getContinuous()
                - ControlifyActions.WALK_BACKWARD.on(controller).continuous().getContinuous();

        GameplayQolMath.SprintDecision decision = STATE.update(
                forward,
                togglePressed,
                player.isSprinting(),
                player.isShiftKeyDown(),
                player.isUsingItem(),
                HudHotbarWheelManager.isWheelOpen(),
                player.getAbilities().flying);

        if (decision == GameplayQolMath.SprintDecision.START_SPRINT) {
            boolean canSprint = (player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly)
                    && !player.hasEffect(MobEffects.BLINDNESS)
                    && !player.horizontalCollision;
            if (canSprint) {
                player.setSprinting(true);
            }
        } else if (decision == GameplayQolMath.SprintDecision.STOP_SPRINT) {
            player.setSprinting(false);
        }
    }

    private static void clearStickyControlifySprintToggle(LocalPlayer player) {
        if (DUAL_INPUT2_FIELD == null || SPRINT_TOGGLED_FIELD == null || !(player.input instanceof DualInput dual)) {
            return;
        }
        try {
            Object sub = DUAL_INPUT2_FIELD.get(dual);
            if (sub instanceof ControllerPlayerMovement cpm && SPRINT_TOGGLED_FIELD.getBoolean(cpm)) {
                SPRINT_TOGGLED_FIELD.setBoolean(cpm, false);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }
}
