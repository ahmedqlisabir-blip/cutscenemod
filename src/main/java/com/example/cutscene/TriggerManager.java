package com.example.cutscene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TriggerManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path TRIGGERS_FILE = FMLPaths.CONFIGDIR.get().resolve("cutscenes").resolve("triggers.json");

    private static final List<TriggerZone> TRIGGERS = new ArrayList<>();
    private static final Set<Integer> INSIDE_INDICES = new HashSet<>();
    private static final Set<Integer> FIRED_ONCE_INDICES = new HashSet<>();
    private static boolean loaded = false;

    public static class TriggerZone {
        public String cutsceneName;
        public String dimension;
        public double x;
        public double y;
        public double z;
        public double radius;
        public boolean once;

        public TriggerZone() {
        }

        public TriggerZone(String cutsceneName, String dimension, double x, double y, double z, double radius, boolean once) {
            this.cutsceneName = cutsceneName;
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.once = once;
        }
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        loadFromFile();
    }

    public static void addTrigger(Minecraft client, String rawName, double radius, boolean once) {
        ensureLoaded();
        if (client.player == null || client.level == null) return;

        String name = CutsceneManager.sanitizeName(rawName);
        if (name.isEmpty()) return;

        String dim = client.level.dimension().location().toString();
        LocalPlayer p = client.player;

        int newIndex = TRIGGERS.size();
        TRIGGERS.add(new TriggerZone(name, dim, p.getX(), p.getY(), p.getZ(), radius, once));

        // Помечаем, что игрок уже внутри, чтобы катсцена не включилась мгновенно в ту же секунду
        INSIDE_INDICES.add(newIndex);
        saveToFile();
    }

    public static boolean removeTrigger(int oneBasedIndex) {
        ensureLoaded();
        int idx = oneBasedIndex - 1;
        if (idx < 0 || idx >= TRIGGERS.size()) return false;
        TRIGGERS.remove(idx);
        INSIDE_INDICES.clear();
        FIRED_ONCE_INDICES.clear();
        saveToFile();
        return true;
    }

    public static void clearTriggers() {
        ensureLoaded();
        TRIGGERS.clear();
        INSIDE_INDICES.clear();
        FIRED_ONCE_INDICES.clear();
        saveToFile();
    }

    public static void resetFired() {
        FIRED_ONCE_INDICES.clear();
        INSIDE_INDICES.clear();
    }

    public static void onWorldUnload() {
        INSIDE_INDICES.clear();
        FIRED_ONCE_INDICES.clear();
    }

    public static List<TriggerZone> getTriggers() {
        ensureLoaded();
        return Collections.unmodifiableList(TRIGGERS);
    }

    public static void tick(Minecraft client) {
        if (client.player == null || client.level == null) return;
        ensureLoaded();
        if (TRIGGERS.isEmpty()) return;

        String currentDim = client.level.dimension().location().toString();
        double px = client.player.getX();
        double py = client.player.getY();
        double pz = client.player.getZ();

        for (int i = 0; i < TRIGGERS.size(); i++) {
            TriggerZone t = TRIGGERS.get(i);
            if (!currentDim.equals(t.dimension)) {
                INSIDE_INDICES.remove(i);
                continue;
            }

            double dx = px - t.x;
            double dy = py - t.y;
            double dz = pz - t.z;
            boolean inside = (dx * dx + dy * dy + dz * dz) <= (t.radius * t.radius);
            boolean wasInside = INSIDE_INDICES.contains(i);

            if (inside) {
                INSIDE_INDICES.add(i);

                if (!wasInside && !CutsceneManager.isPlaying()) {
                    if (t.once && FIRED_ONCE_INDICES.contains(i)) {
                        continue;
                    }

                    if (!CutsceneManager.load(t.cutsceneName)) {
                        client.player.sendSystemMessage(Component.literal(
                                "§cКатсцена '" + t.cutsceneName + "' не найдена! Сохрани её через /cs save " + t.cutsceneName));
                        continue;
                    }

                    if (CutsceneManager.play(false)) {
                        if (t.once) {
                            FIRED_ONCE_INDICES.add(i);
                        }
                    } else {
                        client.player.sendSystemMessage(Component.literal(
                                "§cВ катсцене '" + t.cutsceneName + "' меньше 2 точек!"));
                    }
                }
            } else {
                INSIDE_INDICES.remove(i);
            }
        }
    }

    private static void saveToFile() {
        try {
            Files.createDirectories(TRIGGERS_FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(TRIGGERS_FILE)) {
                GSON.toJson(TRIGGERS, writer);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void loadFromFile() {
        if (!Files.exists(TRIGGERS_FILE)) return;

        try (Reader reader = Files.newBufferedReader(TRIGGERS_FILE)) {
            Type listType = new TypeToken<ArrayList<TriggerZone>>() {}.getType();
            List<TriggerZone> loadedList = GSON.fromJson(reader, listType);
            if (loadedList != null) {
                TRIGGERS.clear();
                TRIGGERS.addAll(loadedList);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
