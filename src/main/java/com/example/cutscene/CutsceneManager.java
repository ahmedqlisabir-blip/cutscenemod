package com.example.cutscene;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CutsceneManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path SAVE_DIR = FMLPaths.CONFIGDIR.get().resolve("cutscenes");

    private static final List<CutsceneKeyframe> KEYFRAMES = new ArrayList<>();
    private static boolean playing = false;
    private static boolean looping = false;
    private static long startTimeMs = 0L;

    public static class CameraState {
        public final double x, y, z;
        public final float yaw, pitch;

        public CameraState(double x, double y, double z, float yaw, float pitch) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    public static void addKeyframe(double x, double y, double z, float yaw, float pitch, float seconds) {
        long durationMs = Math.max(100L, Math.round(seconds * 1000.0f));
        KEYFRAMES.add(new CutsceneKeyframe(x, y, z, yaw, pitch, durationMs));
    }

    public static boolean undo() {
        if (KEYFRAMES.isEmpty()) return false;
        KEYFRAMES.remove(KEYFRAMES.size() - 1);
        return true;
    }

    public static void clear() {
        stop();
        KEYFRAMES.clear();
    }

    public static List<CutsceneKeyframe> getKeyframes() {
        return Collections.unmodifiableList(KEYFRAMES);
    }

    public static boolean play(boolean loop) {
        if (KEYFRAMES.size() < 2) {
            return false;
        }
        looping = loop;
        playing = true;
        startTimeMs = System.currentTimeMillis();
        return true;
    }

    public static void stop() {
        playing = false;
        looping = false;
    }

    public static boolean isPlaying() {
        return playing;
    }

    public static long getTotalDurationMs() {
        long total = 0L;
        for (int i = 0; i < KEYFRAMES.size() - 1; i++) {
            total += KEYFRAMES.get(i).durationMs;
        }
        return total;
    }

    public static CameraState getCurrentState() {
        if (!playing || KEYFRAMES.size() < 2) {
            return null;
        }

        long totalDuration = getTotalDurationMs();
        if (totalDuration <= 0L) {
            stop();
            return null;
        }

        long elapsed = System.currentTimeMillis() - startTimeMs;
        if (elapsed >= totalDuration) {
            if (looping) {
                elapsed %= totalDuration;
                startTimeMs = System.currentTimeMillis() - elapsed;
            } else {
                stop();
                return null;
            }
        }

        int segIndex = 0;
        long segElapsed = elapsed;
        for (int i = 0; i < KEYFRAMES.size() - 1; i++) {
            long segDuration = KEYFRAMES.get(i).durationMs;
            if (segElapsed <= segDuration) {
                segIndex = i;
                break;
            }
            segElapsed -= segDuration;
        }

        CutsceneKeyframe p1 = KEYFRAMES.get(segIndex);
        CutsceneKeyframe p2 = KEYFRAMES.get(segIndex + 1);
        CutsceneKeyframe p0 = segIndex > 0 ? KEYFRAMES.get(segIndex - 1) : p1;
        CutsceneKeyframe p3 = segIndex + 2 < KEYFRAMES.size() ? KEYFRAMES.get(segIndex + 2) : p2;

        double t = p1.durationMs > 0 ? (double) segElapsed / p1.durationMs : 1.0;

        double x = catmullRom(p0.x, p1.x, p2.x, p3.x, t);
        double y = catmullRom(p0.y, p1.y, p2.y, p3.y, t);
        double z = catmullRom(p0.z, p1.z, p2.z, p3.z, t);

        float a1 = p1.yaw;
        float a0 = a1 + Mth.wrapDegrees(p0.yaw - a1);
        float a2 = a1 + Mth.wrapDegrees(p2.yaw - a1);
        float a3 = a2 + Mth.wrapDegrees(p3.yaw - a2);

        float yaw = (float) catmullRom(a0, a1, a2, a3, t);
        float pitch = Mth.clamp((float) catmullRom(p0.pitch, p1.pitch, p2.pitch, p3.pitch, t), -90.0f, 90.0f);

        return new CameraState(x, y, z, yaw, pitch);
    }

    private static double catmullRom(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;
        return 0.5 * (
                (2.0 * p1) +
                (-p0 + p2) * t +
                (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2 +
                (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3
        );
    }

    public static String sanitizeName(String name) {
        return name.replaceAll("[^a-zA-Z0-9_-]", "");
    }

    public static boolean save(String rawName) {
        String name = sanitizeName(rawName);
        if (name.isEmpty() || KEYFRAMES.isEmpty()) return false;

        try {
            Files.createDirectories(SAVE_DIR);
            Path file = SAVE_DIR.resolve(name + ".json");
            try (Writer writer = Files.newBufferedWriter(file)) {
                GSON.toJson(KEYFRAMES, writer);
            }
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    public static boolean load(String rawName) {
        String name = sanitizeName(rawName);
        if (name.isEmpty()) return false;

        Path file = SAVE_DIR.resolve(name + ".json");
        if (!Files.exists(file)) return false;

        try (Reader reader = Files.newBufferedReader(file)) {
            Type listType = new TypeToken<ArrayList<CutsceneKeyframe>>() {}.getType();
            List<CutsceneKeyframe> loaded = GSON.fromJson(reader, listType);
            if (loaded == null) return false;

            stop();
            KEYFRAMES.clear();
            KEYFRAMES.addAll(loaded);
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }
}
