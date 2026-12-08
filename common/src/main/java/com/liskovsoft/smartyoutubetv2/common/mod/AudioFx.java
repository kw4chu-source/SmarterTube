package com.liskovsoft.smartyoutubetv2.common.mod;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/**
 * MOD: state and presets of the audio enhancer "Compressor &amp; Wider 1.1" (Winamp DSP, M. Pesch 2003).<br/>
 * The processing is a bit-exact port of the original ({@link CwDsp}), see the compwide project.
 * The settings are applied live: {@link AudioFxProcessor} reads {@link #getState()} on every buffer.
 */
public class AudioFx {
    private static final String PREFS_NAME = "mod_prefs";
    private static final String AUDIO_FX_ENABLED = "audio_fx_enabled";
    private static final String AUDIO_FX_PRESET_OLD = "audio_fx_preset"; // old order: Standard first
    private static final String AUDIO_FX_PRESET = "audio_fx_preset_v2"; // original order
    private static final String AUDIO_FX_SRATE_SCALING = "audio_fx_srate_scaling";
    private static final String AUDIO_FX_FIX_OVERFLOW = "audio_fx_fix_overflow";
    private static final String AUDIO_HFX_LEVEL = "audio_hfx_level";
    private static final String AUDIO_STEREOIZE = "audio_stereoize";
    /**
     * Debug: when this file exists in the app's external files dir, the processor dumps its
     * input/output pcm and block sizes there (for the null test against the original).
     */
    private static final String DUMP_TRIGGER = "cw_dump";
    public static final Preset[] PRESETS = new Preset[CwDsp.PRESET_NAMES.length];

    static {
        for (int i = 0; i < PRESETS.length; i++) {
            PRESETS[i] = new Preset(CwDsp.PRESET_NAMES[i]);
        }
    }

    private static AudioFx sInstance;
    private final SharedPreferences mPrefs;
    private final Context mContext;
    private volatile State mState;
    private int mPresetSerial;

    public static class Preset {
        public final String name;

        Preset(String name) {
            this.name = name;
        }
    }

    /**
     * Immutable, for the audio thread. A new presetSerial means "a preset was chosen": like the
     * original's combo box this also resets the gain to 1. Other changes (on/off) keep the gain.
     */
    public static class State {
        public final CwDsp.Params params;
        public final int presetSerial;
        /** HF reconstruction before the compressor ({@link HfxDsp}): 0 = off, 1..3 (end of band detected on the fly). */
        public final int hfxLevel;
        /** Pseudo-stereo for mono / near-mono sources ({@link HfxDsp}). */
        public final boolean stereoize;

        State(CwDsp.Params params, int presetSerial, int hfxLevel, boolean stereoize) {
            this.params = params;
            this.presetSerial = presetSerial;
            this.hfxLevel = hfxLevel;
            this.stereoize = stereoize;
        }
    }

    private AudioFx(Context context) {
        mContext = context.getApplicationContext();
        mPrefs = mContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        migrate();
        updateState();
    }

    public static synchronized AudioFx instance(Context context) {
        if (sInstance == null) {
            sInstance = new AudioFx(context);
        }

        return sInstance;
    }

    public State getState() {
        return mState;
    }

    public boolean isEnabled() {
        return mPrefs.getBoolean(AUDIO_FX_ENABLED, false);
    }

    public synchronized void setEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(AUDIO_FX_ENABLED, enabled).apply();
        updateState();
    }

    public int getPresetIndex() {
        int index = mPrefs.getInt(AUDIO_FX_PRESET, CwDsp.PRESET_STANDARD);
        return index >= 0 && index < PRESETS.length ? index : CwDsp.PRESET_STANDARD;
    }

    public synchronized void setPresetIndex(int index) {
        mPrefs.edit().putInt(AUDIO_FX_PRESET, index).apply();
        mPresetSerial++;
        updateState();
    }

    /**
     * true (default): gain steps scaled by 44100/rate, so 48 kHz sounds like 44.1 kHz did in Winamp
     * (what the original does once its config dialog was opened during playback).
     * false: the original right after start (same steps per sample at any rate).
     */
    public boolean isSrateScaling() {
        return mPrefs.getBoolean(AUDIO_FX_SRATE_SCALING, true);
    }

    /**
     * false (default): bit-exact, including the original's click when a loud onset follows a quiet
     * passage at high gain. true: saturate there instead.
     */
    public boolean isFixOverflow() {
        return mPrefs.getBoolean(AUDIO_FX_FIX_OVERFLOW, false);
    }

    /** HF reconstruction ("upscaler"): 0 = off (default), 1 = light, 2 = medium, 3 = strong. */
    public int getHfxLevel() {
        int level = mPrefs.getInt(AUDIO_HFX_LEVEL, HfxDsp.LEVEL_OFF);
        return level >= 0 && level <= 3 ? level : HfxDsp.LEVEL_OFF;
    }

    public synchronized void setHfxLevel(int level) {
        mPrefs.edit().putInt(AUDIO_HFX_LEVEL, level).apply();
        updateState();
    }

    /** Pseudo-stereo for mono clips (old VHS/TV rips); fades out by itself on real stereo. */
    public boolean isStereoize() {
        return mPrefs.getBoolean(AUDIO_STEREOIZE, false);
    }

    public synchronized void setStereoize(boolean stereoize) {
        mPrefs.edit().putBoolean(AUDIO_STEREOIZE, stereoize).apply();
        updateState();
    }

    File getDumpDir() {
        File dir = mContext.getExternalFilesDir(null);
        return dir != null && new File(dir, DUMP_TRIGGER).exists() ? dir : null;
    }

    private void updateState() {
        CwDsp.Params params = CwDsp.preset(getPresetIndex(), isSrateScaling(), isFixOverflow())
                .with(isEnabled(), isSrateScaling(), isFixOverflow());
        mState = new State(params, mPresetSerial, getHfxLevel(), isStereoize());
    }

    private void migrate() {
        if (!mPrefs.contains(AUDIO_FX_PRESET) && mPrefs.contains(AUDIO_FX_PRESET_OLD)) {
            int old = mPrefs.getInt(AUDIO_FX_PRESET_OLD, 0);
            // the old list was the original's order reversed
            int index = old >= 0 && old < PRESETS.length ? PRESETS.length - 1 - old : CwDsp.PRESET_STANDARD;
            mPrefs.edit().putInt(AUDIO_FX_PRESET, index).remove(AUDIO_FX_PRESET_OLD).apply();
        }
    }
}
