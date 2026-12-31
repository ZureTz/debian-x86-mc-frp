package com.zuretz.controllerqol;

import dev.isxander.controlify.api.ControlifyApi;
import dev.isxander.controlify.api.controller.Controller;
import dev.isxander.controlify.api.ingame.look.LookEvents;
import dev.isxander.controlify.impl.action.ControlifyActions;
import dev.isxander.controlify.impl.utils.MinecraftUtil;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class AimFrictionManager {
    private static final Identifier SCALER_ID =
            Identifier.fromNamespaceAndPath("controller_qol_compat", "aim_friction_scaler");
    private static final double MELEE_RANGE = 6.5;
    private static final double RANGED_RANGE = 36.0;
    private static final double HITBOX_PADDING = 0.14;

    private AimFrictionManager() {
    }

    static void register() {
        LookEvents.REGISTER.subscribeForever(registry -> registry.registerScaler(
                SCALER_ID,
                controller -> (ctx, scales) -> {
                    if (!ControlifyApi.get().currentInputMode().isController()
                            || HudHotbarWheelManager.isWheelOpen()
                            || MinecraftUtil.getScreen() != null) {
                        return;
                    }
                    LocalPlayer player = ctx.player();
                    if (player == null || player.level() == null || !player.isAlive() || player.isSpectator()) {
                        return;
                    }
                    if (!isRightStickMoving(ctx.controller())) {
                        return;
                    }

                    double scale = computeTargetFrictionScale(player);
                    if (scale < 0.999) {
                        scales.rate(scale, scale);
                    }
                }));
    }

    private static double computeTargetFrictionScale(LocalPlayer player) {
        boolean ranged = isRangedWeapon(player.getMainHandItem())
                || (player.isUsingItem() && isRangedWeapon(player.getUseItem()));
        double maxDist = ranged ? RANGED_RANGE : MELEE_RANGE;

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0f);
        AABB searchBox = player.getBoundingBox().inflate(maxDist);
        List<LivingEntity> candidates = player.level().getEntitiesOfClass(LivingEntity.class, searchBox);
        if (candidates.isEmpty()) {
            return 1.0;
        }

        double bestScale = 1.0;
        for (LivingEntity target : candidates) {
            if (target == player || !target.isAlive() || !target.isPickable() || target.isInvisibleTo(player)) {
                continue;
            }
            boolean validHostile = (target instanceof Enemy)
                    || (ranged && target instanceof Mob && !target.isAlliedTo(player));
            if (!validHostile) {
                continue;
            }

            AABB box = target.getBoundingBox().inflate(HITBOX_PADDING);
            Vec3 center = box.getCenter();
            Vec3 toCenter = center.subtract(eye);
            double proj = toCenter.dot(look);
            if (proj <= 0.1 || proj > maxDist + 1.0) {
                continue;
            }

            Vec3 rayPoint = eye.add(look.scale(proj));
            double cx = Math.clamp(rayPoint.x, box.minX, box.maxX);
            double cy = Math.clamp(rayPoint.y, box.minY, box.maxY);
            double cz = Math.clamp(rayPoint.z, box.minZ, box.maxZ);

            double angleDeg;
            if (cx == rayPoint.x && cy == rayPoint.y && cz == rayPoint.z) {
                angleDeg = 0.0;
            } else {
                Vec3 toClosest = new Vec3(cx - eye.x, cy - eye.y, cz - eye.z);
                double len = toClosest.length();
                if (len < 1.0e-4 || len > maxDist) {
                    continue;
                }
                double cos = Math.clamp(toClosest.dot(look) / len, -1.0, 1.0);
                angleDeg = Math.toDegrees(Math.acos(cos));
            }

            if (angleDeg >= GameplayQolMath.AIM_FRICTION_MARGIN_DEG) {
                continue;
            }
            if (!player.hasLineOfSight(target)) {
                continue;
            }

            double scale = GameplayQolMath.computeAimFrictionScale(
                    angleDeg, GameplayQolMath.AIM_FRICTION_MARGIN_DEG, GameplayQolMath.AIM_FRICTION_MIN_SCALE);
            if (scale < bestScale) {
                bestScale = scale;
            }
        }
        return bestScale;
    }

    private static boolean isRightStickMoving(Controller controller) {
        float x = ControlifyActions.LOOK_RIGHT.on(controller).continuous().getContinuous()
                - ControlifyActions.LOOK_LEFT.on(controller).continuous().getContinuous();
        float y = ControlifyActions.LOOK_DOWN.on(controller).continuous().getContinuous()
                - ControlifyActions.LOOK_UP.on(controller).continuous().getContinuous();
        return Math.hypot(x, y) > 0.04;
    }

    private static boolean isRangedWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item instanceof ProjectileWeaponItem || item instanceof TridentItem;
    }
}
