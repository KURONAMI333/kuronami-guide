package com.kuronami.guide.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Random;

/**
 * Subtle, low-overhead ambient background particles shared across every book shell ({@code shell.atmosphere}:
 * {@code none}, {@code petals}, {@code embers}, {@code dust}, {@code stars}). Draws strictly behind the book/scroll
 * frame and stays calm enough never to distract from reading; automatically turns off when {@code reduceMotion} is
 * enabled.
 */
public final class GuideAtmosphere {

    private static final int PARTICLE_COUNT = 26;

    /** Supported atmosphere presets. */
    public static String normalize(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "none";
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "petals" -> "petals";
            case "embers" -> "embers";
            case "dust" -> "dust";
            case "stars" -> "stars";
            default -> "none";
        };
    }

    static final class Particle {
        double x;
        double y;
        double vx;
        double vy;
        double size;
        double phase;
        double life;
        double maxLife;
    }

    private final Particle[] particles = new Particle[PARTICLE_COUNT];
    private final Random random;
    private String preset = "none";
    private int lastW;
    private int lastH;
    private double lastTimeSec = -1.0;

    public GuideAtmosphere() {
        this(0x5EED300L);
    }

    GuideAtmosphere(long seed) {
        this.random = new Random(seed);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            particles[i] = new Particle();
        }
    }

    public void setPreset(@Nullable String raw) {
        String norm = normalize(raw);
        if (norm.equals(preset)) {
            return;
        }
        preset = norm;
        if (lastW > 0 && lastH > 0 && !"none".equals(preset)) {
            reseedAll(lastW, lastH);
        }
    }

    public String preset() {
        return preset;
    }

    /** Advances the particle simulation in pure Java (callable from JUnit without Minecraft). */
    void step(int screenW, int screenH, double elapsedSec) {
        if ("none".equals(preset) || screenW <= 0 || screenH <= 0) {
            return;
        }
        if (lastW != screenW || lastH != screenH) {
            lastW = screenW;
            lastH = screenH;
            reseedAll(screenW, screenH);
        }
        double dt = lastTimeSec < 0.0 ? 0.016 : Math.max(0.0, Math.min(0.05, elapsedSec - lastTimeSec));
        lastTimeSec = elapsedSec;
        for (Particle p : particles) {
            p.life += dt;
            double sway = Math.sin(elapsedSec * 1.6 + p.phase) * ("petals".equals(preset) ? 14.0 : 6.0);
            p.x += (p.vx + sway * 0.35) * dt;
            p.y += p.vy * dt;
            if (p.life >= p.maxLife || p.x < -20 || p.x > screenW + 20 || p.y < -20 || p.y > screenH + 20) {
                spawn(p, screenW, screenH, false);
            }
        }
    }

    int particleCount() {
        return particles.length;
    }

    Particle particle(int index) {
        return particles[index];
    }

    /** Renders the subtle ambient field behind the book/scroll; no-op for {@code none} or when motion is reduced. */
    public void render(GuiGraphicsExtractor g, int screenW, int screenH, double elapsedSec, boolean reduceMotion) {
        if ("none".equals(preset) || reduceMotion || screenW <= 0 || screenH <= 0) {
            return;
        }
        step(screenW, screenH, elapsedSec);
        for (Particle p : particles) {
            double norm = Math.max(0.0, Math.min(1.0, p.life / Math.max(0.1, p.maxLife)));
            double fade = Math.sin(norm * Math.PI);
            int ix = (int) Math.round(p.x);
            int iy = (int) Math.round(p.y);
            int s = Math.max(1, (int) Math.round(p.size));
            switch (preset) {
                case "petals" -> {
                    int a = Math.max(14, (int) (135 * fade));
                    int main = (a << 24) | 0xF2B8C6;
                    int tip = (Math.max(10, a * 2 / 3) << 24) | 0xFDE2E8;
                    g.fill(ix, iy, ix + s + 1, iy + s, main);
                    g.fill(ix + 1, iy - 1, ix + s + 1, iy, tip);
                }
                case "embers" -> {
                    int a = Math.max(18, (int) (155 * fade * (0.7 + 0.3 * Math.sin(elapsedSec * 5.0 + p.phase))));
                    int halo = (Math.max(8, a / 3) << 24) | 0xE67E22;
                    int core = (a << 24) | 0xFFD07A;
                    g.fill(ix - 1, iy - 1, ix + s + 1, iy + s + 1, halo);
                    g.fill(ix, iy, ix + s, iy + s, core);
                }
                case "dust" -> {
                    int a = Math.max(12, (int) (95 * fade * (0.65 + 0.35 * Math.sin(elapsedSec * 2.4 + p.phase))));
                    int mote = (a << 24) | 0xE8D8B8;
                    g.fill(ix, iy, ix + s, iy + s, mote);
                }
                case "stars" -> {
                    double twinkle = 0.45 + 0.55 * Math.sin(elapsedSec * 3.2 + p.phase);
                    int a = Math.max(14, (int) (150 * fade * twinkle));
                    int core = (a << 24) | 0xE6EEFF;
                    int glint = (Math.max(8, a / 3) << 24) | 0x9FC5FF;
                    g.fill(ix, iy, ix + s, iy + s, core);
                    if (s >= 2) {
                        g.fill(ix - 1, iy, ix + s + 1, iy + 1, glint);
                        g.fill(ix, iy - 1, ix + 1, iy + s + 1, glint);
                    }
                }
                default -> {
                }
            }
        }
    }

    private void reseedAll(int screenW, int screenH) {
        for (Particle p : particles) {
            spawn(p, screenW, screenH, true);
        }
    }

    private void spawn(Particle p, int screenW, int screenH, boolean initial) {
        p.phase = random.nextDouble() * Math.PI * 2.0;
        p.maxLife = 4.0 + random.nextDouble() * 4.5;
        p.life = initial ? random.nextDouble() * p.maxLife : 0.0;
        switch (preset) {
            case "petals" -> {
                p.x = random.nextDouble() * screenW;
                p.y = initial ? random.nextDouble() * screenH : -6.0;
                p.vx = -8.0 + (random.nextDouble() - 0.5) * 10.0;
                p.vy = 10.0 + random.nextDouble() * 12.0;
                p.size = 1.6 + random.nextDouble() * 1.4;
            }
            case "embers" -> {
                p.x = random.nextDouble() * screenW;
                p.y = initial ? random.nextDouble() * screenH : screenH + 6.0;
                p.vx = (random.nextDouble() - 0.5) * 12.0;
                p.vy = -16.0 - random.nextDouble() * 18.0;
                p.size = 1.1 + random.nextDouble() * 1.3;
            }
            case "stars" -> {
                p.x = random.nextDouble() * screenW;
                p.y = random.nextDouble() * screenH;
                p.vx = (random.nextDouble() - 0.5) * 3.0;
                p.vy = -2.5 - random.nextDouble() * 3.0;
                p.size = 1.0 + random.nextDouble() * 1.5;
            }
            default -> { // dust
                p.x = random.nextDouble() * screenW;
                p.y = initial ? random.nextDouble() * screenH : screenH * (0.3 + random.nextDouble() * 0.7);
                p.vx = (random.nextDouble() - 0.5) * 8.0;
                p.vy = -5.0 - random.nextDouble() * 7.0;
                p.size = 1.0 + random.nextDouble() * 1.2;
            }
        }
    }
}
