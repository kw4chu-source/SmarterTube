package com.liskovsoft.smartyoutubetv2.common.mod;

/**
 * MOD: bit-exact Java port of "Compressor &amp; Wider 1.1" (Winamp 2 DSP, M. Pesch 2003),
 * 16-bit path. Line-by-line equivalent of compwide/core/cw_dsp.c (cw_process_s16), see
 * compwide/re/NOTES.md for the algorithm recovered from the original binary.<br/>
 * Java gives exactly the arithmetic the original relies on: int wraps like x86, integer
 * division truncates toward zero, (int) of a double truncates toward zero, float/double are
 * strict IEEE. int16*float and float+float are exact in double, so no extended precision.<br/>
 * Plain Java, no Android classes: tested on the desktop against the original DLL.
 */
public final class CwDsp {
    /** Slider values 0..100 (bytes in the original), in the original's field order. */
    public static final class Params {
        public final int stereoWidth, treble, ampMax, ampUp, ampDown, threshold;
        public final boolean enabled;
        /** false: constants for 44.1 kHz whatever the rate (original right after start);
         *  true: steps scaled by 44100/srate (original once its config dialog was opened). */
        public final boolean srateScaling;
        /** true: saturate where the original wraps around (clicks on loud onsets). */
        public final boolean fixOverflow;

        public Params(int stereoWidth, int treble, int ampMax, int ampUp, int ampDown, int threshold,
                      boolean enabled, boolean srateScaling, boolean fixOverflow) {
            this.stereoWidth = stereoWidth & 0xff; this.treble = treble & 0xff; this.ampMax = ampMax & 0xff;
            this.ampUp = ampUp & 0xff; this.ampDown = ampDown & 0xff; this.threshold = threshold & 0xff;
            this.enabled = enabled; this.srateScaling = srateScaling; this.fixOverflow = fixOverflow;
        }

        public Params with(boolean enabled, boolean srateScaling, boolean fixOverflow) {
            return new Params(stereoWidth, treble, ampMax, ampUp, ampDown, threshold, enabled, srateScaling, fixOverflow);
        }
    }

    /** Names exactly as in the original's combo box, same order. */
    public static final String[] PRESET_NAMES = {
            "Simple normalize",
            "Careful compression ('Classic')",
            "Forced compression ('Pop')",
            "'Bass friendly'",
            "'Maximum loud'",
            "'Standard'",
    };
    public static final int PRESET_STANDARD = 5;
    private static final int[][] PRESET_VALUES = {
            {0, 0, 78, 5, 5, 100},
            {0, 0, 78, 29, 82, 26},
            {30, 10, 78, 82, 55, 79},
            {30, 10, 78, 47, 82, 79},
            {50, 24, 100, 92, 72, 100},
            {20, 0, 56, 70, 76, 79},
    };

    public static Params preset(int index, boolean srateScaling, boolean fixOverflow) {
        int[] v = PRESET_VALUES[index];
        return new Params(v[0], v[1], v[2], v[3], v[4], v[5], true, srateScaling, fixOverflow);
    }

    private final int mSampleRate;
    private final int mChannels;
    private Params mParams;
    private float mGain;
    private float mMaxGain, mRaise, mReduce;
    private double mOnePlusReduce;
    private final int[] mY1 = new int[2];
    private final int[] mY2 = new int[2];

    /** Like the original's Init: 'Standard', enabled, gain 1. */
    public CwDsp(int sampleRate, int channels) {
        mSampleRate = sampleRate;
        mChannels = channels;
        mParams = preset(PRESET_STANDARD, false, false);
        recalc(true);
    }

    /** Like moving a slider / the enable box: gain is kept. */
    public void setParams(Params params) {
        mParams = params;
        recalc(false);
    }

    /** Like choosing a preset in the original: params, enabled, gain back to 1. */
    public void applyPreset(Params params) {
        mParams = params;
        recalc(true);
    }

    /** Fresh plugin state (the original itself never does this). */
    public void reset() {
        mGain = 1.0f;
        mY1[0] = mY1[1] = mY2[0] = mY2[1] = 0;
    }

    public float getGain() {
        return mGain;
    }

    public Params getParams() {
        return mParams;
    }

    public int getSampleRate() {
        return mSampleRate;
    }

    public int getChannels() {
        return mChannels;
    }

    private void recalc(boolean resetGain) {
        Params p = mParams;
        double x = p.ampUp / 100.0;
        double x2 = x * x;
        mMaxGain = (float) (0.09 * (double) (float) p.ampMax + 1.0);
        mRaise = (float) (0.0004 * (x2 * x2) + 4e-6);
        mReduce = (float) (0.001 * (double) (100 - p.ampDown) + 0.004);
        if (p.srateScaling) {
            int sr16 = mSampleRate & 0xffff; // the original keeps srate in a 16-bit word
            if (sr16 > 0) {
                double q = 44100.0 / (double) (float) sr16;
                mRaise = (float) (q * mRaise);
                mReduce = (float) (q * mReduce);
            }
        }
        mOnePlusReduce = 1.0 + (double) mReduce;
        if (resetGain) {
            mGain = 1.0f;
        }
    }

    /**
     * One call == one ModifySamples() call of the original.
     * @param buf interleaved 16-bit samples
     * @param offset first sample (not frame) in buf
     * @param frames frames (per channel)
     */
    public void process(short[] buf, int offset, int frames) {
        final int nch = mChannels;
        final Params p = mParams;
        if (!p.enabled || (nch != 1 && nch != 2) || frames <= 0) {
            return;
        }

        final int w = p.stereoWidth, t = p.treble, thr = p.threshold;
        final int thrLevel = 32767 - (100 - thr) * 164;

        // pass 1: widener, treble IIR, clamp
        int b = offset;
        int v0, v1 = 0;
        for (int n = frames; n > 0; n--, b += nch) {
            v0 = buf[b];
            if (nch == 2) {
                v1 = buf[b + 1];
                if (w > 0) {
                    int l0 = buf[b];
                    v0 = v0 - (w * v1) / 200;
                    v1 = v1 - (w * l0) / 200;
                }
            }
            if (t > 0) {
                int y = v0 - (mY2[0] * t) / 200 - (mY1[0] * t) / 400;
                mY2[0] = mY1[0];
                mY1[0] = y;
                v0 = y;
            }
            buf[b] = (short) (v0 > 32766 ? 32766 : v0 < -32766 ? -32766 : v0);
            if (nch == 2) {
                if (t > 0) {
                    int y = v1 - (mY2[1] * t) / 200 - (mY1[1] * t) / 400;
                    mY2[1] = mY1[1];
                    mY1[1] = y;
                    v1 = y;
                }
                buf[b + 1] = (short) (v1 > 32766 ? 32766 : v1 < -32766 ? -32766 : v1);
            }
        }

        // pass 2: gain, clip, gain control
        float gain = mGain;
        final float maxGain = mMaxGain, raise = mRaise, reduce = mReduce;
        final double onePlusReduce = mOnePlusReduce;
        final boolean fix = p.fixOverflow;
        b = offset;
        for (int r = frames; r > 0; r--) {
            int over = 0;
            for (int c = 0; c < nch; c++) {
                int v = (int) ((double) buf[b + c] * (double) gain);
                int av = Math.abs(v);
                // the original keeps only 16 bits of abs(): loud onsets wrap around
                int a = fix ? Math.min(av, 0xffff) : (av & 0xffff);
                if (a >= 0x7ffe) {
                    if (a > over) {
                        over = a;
                    }
                    v = v < 0 ? -32766 : 32766;
                }
                buf[b + c] = (short) v;
            }
            b += nch;

            if (thr < 100 && r > 18) {
                int pk = Math.abs(buf[b + 15]);
                if (nch == 2) {
                    int p2 = Math.abs(buf[b + 16]);
                    if (pk < p2) {
                        pk = p2;
                    }
                }
                if ((double) pk * (double) gain > (double) thrLevel) {
                    gain -= reduce;
                    continue;
                }
            }
            if (over > 0x7ffe) {
                if (onePlusReduce < (double) gain) {
                    gain -= reduce;
                }
            } else if (maxGain > gain) {
                gain += raise;
            }
        }
        mGain = gain;
    }
}
