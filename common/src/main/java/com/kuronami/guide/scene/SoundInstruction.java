package com.kuronami.guide.scene;

import com.kuronami.guide.scene.ponder.foundation.PonderScene;
import com.kuronami.guide.scene.ponder.foundation.instruction.PonderInstruction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/**
 * Plays a sound to the reader when the scene reaches this step. Ponder has no sound step; this one is ours. While the
 * player skips ahead (back, next, replay) the scene is ticked through silently, so a jump does not fire every sound on
 * the way.
 */
public final class SoundInstruction extends PonderInstruction {

    /** True while a scene is being fast-forwarded; sounds are skipped. */
    static boolean silent;

    private final SoundEvent sound;
    private final float volume;
    private final float pitch;

    public SoundInstruction(ResourceLocation sound, float volume, float pitch) {
        this.sound = SoundEvent.createVariableRangeEvent(sound);
        this.volume = volume;
        this.pitch = pitch;
    }

    @Override
    public boolean isComplete() {
        return true;
    }

    @Override
    public void tick(PonderScene scene) {
        if (!silent && volume > 0) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
        }
    }
}
