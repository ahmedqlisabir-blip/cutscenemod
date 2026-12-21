package com.example.cutscene;

public class CutsceneKeyframe {
    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public long durationMs;

    public CutsceneKeyframe() {
    }

    public CutsceneKeyframe(double x, double y, double z, float yaw, float pitch, long durationMs) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.durationMs = durationMs;
    }
}
