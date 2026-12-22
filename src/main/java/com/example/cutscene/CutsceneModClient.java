package com.example.cutscene;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

public class CutsceneModClient {
    private static final KeyMapping ADD_POINT_KEY = new KeyMapping(
            "Добавить точку (Cutscene)",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_K,
            "Cutscene Mod"
    );

    private static final KeyMapping TOGGLE_PLAY_KEY = new KeyMapping(
            "Старт / Стоп (Cutscene)",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            "Cutscene Mod"
    );

    @Mod.EventBusSubscriber(modid = CutsceneMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ModBusEvents {
        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(ADD_POINT_KEY);
            event.register(TOGGLE_PLAY_KEY);
        }
    }

    @Mod.EventBusSubscriber(modid = CutsceneMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static class ForgeBusEvents {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;

            Minecraft client = Minecraft.getInstance();
            if (client.level == null) {
                if (CutsceneManager.isPlaying()) CutsceneManager.stop();
                TriggerManager.onWorldUnload();
                return;
            }

            // Кнопки K и P работают только с правами оператора и в Креативе
            while (ADD_POINT_KEY.consumeClick()) {
                if (!canEditCutscenes(client)) continue;
                addCurrentCameraPoint(client, 2.0f);
            }

            while (TOGGLE_PLAY_KEY.consumeClick()) {
                if (!canEditCutscenes(client)) continue;
                if (CutsceneManager.isPlaying()) {
                    CutsceneManager.stop();
                    sendMsg(client, "§eКатсцена остановлена.");
                } else if (CutsceneManager.play(false)) {
                    sendMsg(client, "§aЗапуск катсцены...");
                } else {
                    sendMsg(client, "§cНужно минимум 2 точки!");
                }
            }

            // Триггеры продолжают срабатывать для всех игроков (включая Выживание)
            TriggerManager.tick(client);
        }

        @SubscribeEvent
        public static void onMovementInput(MovementInputUpdateEvent event) {
            if (CutsceneManager.isPlaying()) {
                var input = event.getInput();
                input.forwardImpulse = 0;
                input.leftImpulse = 0;
                input.up = false;
                input.down = false;
                input.left = false;
                input.right = false;
                input.jumping = false;
                input.shiftKeyDown = false;
            }
        }

        @SubscribeEvent
        public static void onRenderGui(RenderGuiEvent.Pre event) {
            if (CutsceneManager.isPlaying()) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onRenderHand(RenderHandEvent event) {
            if (CutsceneManager.isPlaying()) {
                event.setCanceled(true);
            }
        }

        @SubscribeEvent
        public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal("cs")
                    // Запрет всей команды /cs для игроков без прав и в Выживании
                    .requires(src -> canEditCutscenes(Minecraft.getInstance()))
                    .then(Commands.literal("add")
                            .executes(ctx -> {
                                addCurrentCameraPoint(Minecraft.getInstance(), 2.0f);
                                return 1;
                            })
                            .then(Commands.argument("seconds", FloatArgumentType.floatArg(0.1f))
                                    .executes(ctx -> {
                                        float sec = FloatArgumentType.getFloat(ctx, "seconds");
                                        addCurrentCameraPoint(Minecraft.getInstance(), sec);
                                        return 1;
                                    })))
                    .then(Commands.literal("undo")
                            .executes(ctx -> {
                                if (CutsceneManager.undo()) {
                                    final int count = CutsceneManager.getKeyframes().size();
                                    ctx.getSource().sendSuccess(() -> Component.literal("§eПоследняя точка удалена. Осталось: " + count), false);
                                } else {
                                    ctx.getSource().sendFailure(Component.literal("Список точек пуст."));
                                }
                                return 1;
                            }))
                    .then(Commands.literal("clear")
                            .executes(ctx -> {
                                CutsceneManager.clear();
                                ctx.getSource().sendSuccess(() -> Component.literal("§eВсе точки очищены."), false);
                                return 1;
                            }))
                    .then(Commands.literal("list")
                            .executes(ctx -> {
                                var list = CutsceneManager.getKeyframes();
                                if (list.isEmpty()) {
                                    ctx.getSource().sendSuccess(() -> Component.literal("§7Точек пока нет."), false);
                                    return 1;
                                }
                                final int count = list.size();
                                ctx.getSource().sendSuccess(() -> Component.literal("§6Точки (" + count + "):"), false);
                                for (int i = 0; i < list.size(); i++) {
                                    var k = list.get(i);
                                    final String line = String.format(Locale.US,
                                            "§7#%d: (%.1f, %.1f, %.1f) | %.1f сек",
                                            i + 1, k.x, k.y, k.z, k.durationMs / 1000.0);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                }
                                return 1;
                            }))
                    .then(Commands.literal("play")
                            .executes(ctx -> {
                                if (CutsceneManager.play(false)) {
                                    ctx.getSource().sendSuccess(() -> Component.literal("§aКатсцена запущена!"), false);
                                } else {
                                    ctx.getSource().sendFailure(Component.literal("Добавь минимум 2 точки командой /cs add."));
                                }
                                return 1;
                            }))
                    .then(Commands.literal("loop")
                            .executes(ctx -> {
                                if (CutsceneManager.play(true)) {
                                    ctx.getSource().sendSuccess(() -> Component.literal("§aКатсцена запущена в цикле! Остановить: /cs stop или P."), false);
                                } else {
                                    ctx.getSource().sendFailure(Component.literal("Добавь минимум 2 точки."));
                                }
                                return 1;
                            }))
                    .then(Commands.literal("stop")
                            .executes(ctx -> {
                                CutsceneManager.stop();
                                ctx.getSource().sendSuccess(() -> Component.literal("§eКатсцена остановлена."), false);
                                return 1;
                            }))
                    .then(Commands.literal("save")
                            .then(Commands.argument("name", StringArgumentType.word())
                                    .executes(ctx -> {
                                        String name = StringArgumentType.getString(ctx, "name");
                                        if (CutsceneManager.save(name)) {
                                            final String clean = CutsceneManager.sanitizeName(name);
                                            ctx.getSource().sendSuccess(() -> Component.literal("§aСохранено в config/cutscenes/" + clean + ".json"), false);
                                        } else {
                                            ctx.getSource().sendFailure(Component.literal("Не удалось сохранить (нет точек или неверное имя)."));
                                        }
                                        return 1;
                                    })))
                    .then(Commands.literal("load")
                            .then(Commands.argument("name", StringArgumentType.word())
                                    .executes(ctx -> {
                                        String name = StringArgumentType.getString(ctx, "name");
                                        if (CutsceneManager.load(name)) {
                                            final int count = CutsceneManager.getKeyframes().size();
                                            ctx.getSource().sendSuccess(() -> Component.literal("§aЗагружено точек: " + count), false);
                                        } else {
                                            ctx.getSource().sendFailure(Component.literal("Файл не найден или повреждён."));
                                        }
                                        return 1;
                                    })))
                    .then(Commands.literal("trigger")
                            .then(Commands.literal("add")
                                    .then(Commands.argument("name", StringArgumentType.word())
                                            .then(Commands.argument("radius", DoubleArgumentType.doubleArg(0.5))
                                                    .executes(ctx -> {
                                                        String name = StringArgumentType.getString(ctx, "name");
                                                        double radius = DoubleArgumentType.getDouble(ctx, "radius");
                                                        TriggerManager.addTrigger(Minecraft.getInstance(), name, radius, false);
                                                        final String clean = CutsceneManager.sanitizeName(name);
                                                        final double r = radius;
                                                        ctx.getSource().sendSuccess(() -> Component.literal(
                                                                String.format(Locale.US, "§aТриггер '%s' создан (радиус: %.1f, повторный). Отойди и зайди снова для теста!", clean, r)), false);
                                                        return 1;
                                                    })
                                                    .then(Commands.argument("once", BoolArgumentType.bool())
                                                            .executes(ctx -> {
                                                                String name = StringArgumentType.getString(ctx, "name");
                                                                double radius = DoubleArgumentType.getDouble(ctx, "radius");
                                                                boolean once = BoolArgumentType.getBool(ctx, "once");
                                                                TriggerManager.addTrigger(Minecraft.getInstance(), name, radius, once);
                                                                final String clean = CutsceneManager.sanitizeName(name);
                                                                final double r = radius;
                                                                final String mode = once ? "одноразовый" : "повторный";
                                                                ctx.getSource().sendSuccess(() -> Component.literal(
                                                                        String.format(Locale.US, "§aТриггер '%s' создан (радиус: %.1f, %s). Отойди и зайди снова для теста!", clean, r, mode)), false);
                                                                return 1;
                                                            })))))
                            .then(Commands.literal("list")
                                    .executes(ctx -> {
                                        var list = TriggerManager.getTriggers();
                                        if (list.isEmpty()) {
                                            ctx.getSource().sendSuccess(() -> Component.literal("§7Триггеров пока нет."), false);
                                            return 1;
                                        }
                                        final int count = list.size();
                                        ctx.getSource().sendSuccess(() -> Component.literal("§6Триггеры (" + count + "):"), false);
                                        for (int i = 0; i < list.size(); i++) {
                                            var t = list.get(i);
                                            final String line = String.format(Locale.US,
                                                    "§7#%d: '%s' | (%.1f, %.1f, %.1f) R=%.1f | %s",
                                                    i + 1, t.cutsceneName, t.x, t.y, t.z, t.radius,
                                                    t.once ? "1 раз" : "повтор");
                                            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                        }
                                        return 1;
                                    }))
                            .then(Commands.literal("remove")
                                    .then(Commands.argument("number", IntegerArgumentType.integer(1))
                                            .executes(ctx -> {
                                                int num = IntegerArgumentType.getInteger(ctx, "number");
                                                if (TriggerManager.removeTrigger(num)) {
                                                    final int n = num;
                                                    ctx.getSource().sendSuccess(() -> Component.literal("§eТриггер #" + n + " удалён."), false);
                                                } else {
                                                    ctx.getSource().sendFailure(Component.literal("Триггера с таким номером нет."));
                                                }
                                                return 1;
                                            })))
                            .then(Commands.literal("reset")
                                    .executes(ctx -> {
                                        TriggerManager.resetFired();
                                        ctx.getSource().sendSuccess(() -> Component.literal("§eОдноразовые триггеры сброшены — сработают снова."), false);
                                        return 1;
                                    }))
                            .then(Commands.literal("clear")
                                    .executes(ctx -> {
                                        TriggerManager.clearTriggers();
                                        ctx.getSource().sendSuccess(() -> Component.literal("§eВсе триггеры удалены."), false);
                                        return 1;
                                    })))
            );
        }
    }

    private static boolean canEditCutscenes(Minecraft client) {
        return client.player != null
                && client.player.hasPermissions(2)
                && client.player.isCreative();
    }

    private static void addCurrentCameraPoint(Minecraft client, float seconds) {
        if (!canEditCutscenes(client)) return;
        Camera cam = client.gameRenderer.getMainCamera();
        Vec3 pos = cam.getPosition();
        CutsceneManager.addKeyframe(pos.x, pos.y, pos.z, cam.getYRot(), cam.getXRot(), seconds);
        int count = CutsceneManager.getKeyframes().size();
        sendMsg(client, String.format(Locale.US, "§aТочка #%d добавлена (переход: %.1f сек).", count, seconds));
    }

    private static void sendMsg(Minecraft client, String text) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(text));
        }
    }
}
