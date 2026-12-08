package com.liskovsoft.smartyoutubetv2.common.mod;

/**
 * MOD: restoration of old / lossy audio, before Compressor &amp; Wider. Two independent parts:
 * <ol>
 *   <li><b>HF reconstruction</b> ("upscaler", bandwidth extension). The end of the band (fc) is
 *       detected on the fly from a long-term spectrum (VHS/TV rips end at 10-14 kHz, YouTube AAC at
 *       16 kHz). Per channel: source band [fc/2, min(fc, fs/4)] -> its square divided by its RMS
 *       (only the 2nd harmonic, fc..2*srcHi &lt;= fs/2, no aliasing) -> 4th-order HP at fc -> added.
 *       Adaptive level, one gain for both channels: the band above fc is filled up to
 *       {@code ratio * energy(source band)} minus what is already there, so full-band material
 *       and silence get nothing.</li>
 *   <li><b>Pseudo-stereo</b> for mono / near-mono: L = M + k*D, R = M - k*D, D = M above ~300 Hz
 *       through a chain of Schroeder all-passes. L+R stays exactly 2M (mono-compatible), bass stays
 *       centred. k fades out as the input's own side signal grows, so real stereo is untouched.</li>
 * </ol>
 * No look-ahead, no latency. Plain Java, no Android classes: tested on the desktop
 * (compwide/tests/hfx_check.py).
 */
public final class HfxDsp {
    public static final int LEVEL_OFF = 0;
    /** Target energy above fc relative to the source band, per level (1..3). */
    private static final double[] RATIO = {0, 0.03, 0.07, 0.15};
    private static final double MAX_GAIN = 8;
    private static final double EPS_MS = 1e-10;
    private static final double EPS_E = 1e-14;
    private static final double FC_MIN = 6000, FC_MAX = 16000, FC_FULL_BAND = 17000;
    private static final double Q1 = 0.5411961, Q2 = 1.3065630; // 4th-order Butterworth

    // cutoff detector: long-term spectrum of the mono mix
    private static final int N = 2048, HOP = 1024;
    private static final double LTS_TAU = 3.0, WARMUP = 1.0, DROP_DB = 45;

    private final int mSampleRate;
    private final int mChannels;
    private final boolean mSupported;
    private int mLevel;
    private double mRatio;
    private boolean mStereoize;

    // HF reconstruction, biquad coefficients {b0, b1, b2, a1, a2}, transposed direct form II
    private double mFc; // 0 = not detected yet / full band: nothing generated
    private final double[][] mSrcHp = new double[2][];
    private final double[][] mSrcLp = new double[2][];
    private final double[][] mHp = new double[2][];
    // [ch][stage][2], stages: srcHp0, srcHp1, srcLp0, srcLp1, hiHp0, hiHp1, genHp0, genHp1
    private final double[][][] mZ = new double[2][8][2];
    private final double[] mMsSrc = new double[2];
    private double mESrc, mEHi, mEGen, mGain;
    private final double mAlphaE, mAlphaG;

    // detector
    private final float[] mRing = new float[N];
    private int mRingPos, mHopCount;
    private final double[] mWin = new double[N], mRe = new double[N], mIm = new double[N];
    private final double[] mLts = new double[N / 2 + 1];
    private long mFramesSeen;
    private double mCandidate;
    private int mCandidateHits;

    // pseudo-stereo
    private static final double[] AP_MS = {4.1, 6.7, 9.3, 12.9};
    private static final double AP_G = 0.5, WIDTH = 0.45, SIDE_MONO = 0.02, SIDE_STEREO = 0.10;
    private final double[][] mApBuf = new double[AP_MS.length][];
    private final int[] mApPos = new int[AP_MS.length];
    private final double[] mBassHp; // 2nd-order HP at 300 Hz on the decorrelator input
    private final double[] mBassZ = new double[2];
    private double mEMid, mESide, mK;

    public HfxDsp(int sampleRate, int channels) {
        mSampleRate = sampleRate;
        mChannels = channels;
        mSupported = (channels == 1 || channels == 2) && sampleRate >= 2.2 * FC_MIN && sampleRate <= 192000;
        double fs = Math.max(sampleRate, 1);
        mAlphaE = 1 - Math.exp(-1 / (0.010 * fs));
        mAlphaG = 1 - Math.exp(-1 / (0.020 * fs));
        for (int i = 0; i < N; i++) mWin[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / N);
        for (int i = 0; i < AP_MS.length; i++) mApBuf[i] = new double[Math.max(1, (int) Math.round(AP_MS[i] * fs / 1000))];
        mBassHp = biquad(false, 300, 0.7071);
    }

    /** HF reconstruction: 0 = off, 1..3 = light/medium/strong. */
    public void setLevel(int level) {
        mLevel = Math.max(0, Math.min(level, RATIO.length - 1));
        mRatio = RATIO[mLevel];
    }

    public int getLevel() {
        return mLevel;
    }

    /** Pseudo-stereo for mono / near-mono stereo input (stereo output only). */
    public void setStereoize(boolean stereoize) {
        mStereoize = stereoize;
    }

    public boolean isStereoize() {
        return mStereoize;
    }

    public boolean isActive() {
        return mSupported && (mLevel != LEVEL_OFF || (mStereoize && mChannels == 2));
    }

    public int getSampleRate() {
        return mSampleRate;
    }

    public int getChannels() {
        return mChannels;
    }

    public boolean isSupported() {
        return mSupported;
    }

    /** Detected end of the band in Hz, 0 = not yet / full band. */
    public double getCutoff() {
        return mFc;
    }

    public double getGain() {
        return mGain;
    }

    /** Pseudo-stereo amount currently applied (0..WIDTH). */
    public double getWidth() {
        return mK;
    }

    /** Filter state only; the detected cutoff is kept (same video after a seek). */
    public void reset() {
        for (double[][] c : mZ) for (double[] s : c) s[0] = s[1] = 0;
        mMsSrc[0] = mMsSrc[1] = 0;
        mESrc = mEHi = mEGen = mGain = 0;
        for (double[] b : mApBuf) java.util.Arrays.fill(b, 0);
        mBassZ[0] = mBassZ[1] = 0;
        mEMid = mESide = mK = 0;
    }

    /** Forget the detected cutoff (another video): nothing is generated until it is detected again (~1 s). */
    public void resetDetection() {
        java.util.Arrays.fill(mLts, 0);
        java.util.Arrays.fill(mRing, 0);
        mRingPos = mHopCount = 0;
        mFramesSeen = 0;
        mFc = mCandidate = 0;
        mCandidateHits = 0;
    }

    /** In place, interleaved 16-bit. @param offset first sample (not frame) */
    public void process(short[] buf, int offset, int frames) {
        if (!isActive() || frames <= 0) {
            return;
        }

        final int nch = mChannels;
        final boolean hfx = mLevel != LEVEL_OFF;
        final boolean st = mStereoize && nch == 2;
        final double aE = mAlphaE, aG = mAlphaG, ratio = mRatio;
        double eSrc = mESrc, eHi = mEHi, eGen = mEGen, g = mGain;

        for (int i = 0, b = offset; i < frames; i++, b += nch) {
            double x0 = buf[b] * (1.0 / 32768);
            double x1 = nch == 2 ? buf[b + 1] * (1.0 / 32768) : x0;

            if (hfx) {
                feedDetector((x0 + x1) * 0.5);
            }

            if (st) {
                // pseudo-stereo before HF reconstruction, so the generated top follows it
                double m = (x0 + x1) * 0.5, s = (x0 - x1) * 0.5;
                mEMid += aE * 0.1 * (m * m - mEMid); // ~100 ms
                mESide += aE * 0.1 * (s * s - mESide);
                double sr = Math.sqrt(mESide / (mEMid + EPS_MS));
                double kt = sr <= SIDE_MONO ? WIDTH : sr >= SIDE_STEREO ? 0 : WIDTH * (SIDE_STEREO - sr) / (SIDE_STEREO - SIDE_MONO);
                mK += aG * 0.1 * (kt - mK); // ~200 ms
                double d = decorrelate(bq(mBassHp, mBassZ, m));
                x0 += mK * d;
                x1 -= mK * d;
            }

            if (hfx && mFc > 0) {
                double pSrc = 0, pHi = 0, pGen = 0, gen0 = 0, gen1 = 0;
                for (int c = 0; c < nch; c++) {
                    double[][] z = mZ[c];
                    double x = c == 0 ? x0 : x1;
                    double s = bq(mSrcHp[0], z[0], x);
                    s = bq(mSrcHp[1], z[1], s);
                    s = bq(mSrcLp[0], z[2], s);
                    s = bq(mSrcLp[1], z[3], s);
                    double h = bq(mHp[0], z[4], x);
                    h = bq(mHp[1], z[5], h);
                    double ms = mMsSrc[c] += aE * (s * s - mMsSrc[c]);
                    double y = s * s / Math.sqrt(ms + EPS_MS);
                    y = bq(mHp[0], z[6], y);
                    y = bq(mHp[1], z[7], y);
                    pSrc += s * s; pHi += h * h; pGen += y * y;
                    if (c == 0) gen0 = y; else gen1 = y;
                }
                eSrc += aE * (pSrc - eSrc);
                eHi += aE * (pHi - eHi);
                eGen += aE * (pGen - eGen);
                double missing = ratio * eSrc - eHi;
                double target = missing > 0 ? Math.min(Math.sqrt(missing / (eGen + EPS_E)), MAX_GAIN) : 0;
                g += aG * (target - g);
                x0 += g * gen0;
                x1 += g * gen1;
            } else {
                g += aG * (0 - g);
            }

            buf[b] = sat(x0 * 32768);
            if (nch == 2) {
                buf[b + 1] = sat(x1 * 32768);
            }
        }

        mESrc = eSrc; mEHi = eHi; mEGen = eGen; mGain = g;
    }

    private double decorrelate(double x) {
        for (int i = 0; i < mApBuf.length; i++) {
            double[] d = mApBuf[i];
            int p = mApPos[i];
            double dl = d[p];
            double w = x + AP_G * dl; // Schroeder all-pass: y = -g*x + w[n-D], w = x + g*w[n-D]
            d[p] = w;
            mApPos[i] = p + 1 == d.length ? 0 : p + 1;
            x = dl - AP_G * w;
        }
        return x;
    }

    // ---------------------------------------------------------------- cutoff detection

    private void feedDetector(double m) {
        mRing[mRingPos] = (float) m;
        mRingPos = (mRingPos + 1) & (N - 1);
        mFramesSeen++;
        if (++mHopCount < HOP) {
            return;
        }
        mHopCount = 0;

        double energy = 0;
        for (int i = 0; i < N; i++) {
            double v = mRing[(mRingPos + i) & (N - 1)];
            energy += v * v;
            mRe[i] = v * mWin[i];
            mIm[i] = 0;
        }
        if (energy / N < 1e-7) { // below ~-70 dBFS: silence tells nothing about the band
            return;
        }
        fft(mRe, mIm);
        double a = (double) HOP / (LTS_TAU * mSampleRate);
        for (int k = 0; k <= N / 2; k++) {
            double p = (mRe[k] * mRe[k] + mIm[k] * mIm[k]) / energy; // level-independent
            mLts[k] += a * (p - mLts[k]);
        }
        if (mFramesSeen < WARMUP * mSampleRate) {
            return;
        }
        updateCutoff(detectCutoff());
    }

    /** Highest frequency (Hz) whose long-term level is within DROP_DB of the 2-6 kHz average. */
    private double detectCutoff() {
        double binHz = (double) mSampleRate / N;
        int k0 = (int) (2000 / binHz), k1 = (int) (6000 / binHz);
        double ref = 0;
        for (int k = k0; k < k1; k++) ref += mLts[k];
        ref /= (k1 - k0);
        double thr = ref * Math.pow(10, -DROP_DB / 10);
        int kTop = (int) (0.98 * N / 2), kMin = (int) (FC_MIN / binHz);
        for (int k = kTop; k >= kMin + 2; k--) {
            if (mLts[k] > thr && mLts[k - 1] > thr && mLts[k - 2] > thr) {
                return (k + 0.5) * binHz;
            }
        }
        return FC_MIN;
    }

    private void updateCutoff(double raw) {
        double fc = raw >= FC_FULL_BAND ? 0 : Math.round(Math.min(raw, FC_MAX) / 250) * 250.0;
        if (Math.abs(fc - mCandidate) > 500) {
            mCandidate = fc;
            mCandidateHits = 0;
        }
        // a new value must hold for ~0.25 s before the filters move
        if (++mCandidateHits >= 6 && Math.abs(mCandidate - mFc) > 500) {
            setCutoff(mCandidate);
        }
    }

    private void setCutoff(double fc) {
        mFc = fc;
        if (fc <= 0) {
            return;
        }
        double srcHi = Math.min(fc, mSampleRate / 4.0);
        mSrcHp[0] = biquad(false, fc / 2, Q1); mSrcHp[1] = biquad(false, fc / 2, Q2);
        mSrcLp[0] = biquad(true, srcHi, Q1); mSrcLp[1] = biquad(true, srcHi, Q2);
        mHp[0] = biquad(false, fc, Q1); mHp[1] = biquad(false, fc, Q2);
    }

    /** For tests: skip detection. */
    public void forceCutoff(double fc) {
        setCutoff(fc);
        mFramesSeen = Long.MIN_VALUE / 2;
    }

    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j, v = u + len / 2;
                    double xr = re[v] * cr - im[v] * ci, xi = re[v] * ci + im[v] * cr;
                    re[v] = re[u] - xr; im[v] = im[u] - xi;
                    re[u] += xr; im[u] += xi;
                    double t = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = t;
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private static short sat(double v) {
        long r = Math.round(v);
        return (short) (r > 32767 ? 32767 : r < -32768 ? -32768 : r);
    }

    private static double bq(double[] k, double[] z, double x) {
        double y = k[0] * x + z[0];
        z[0] = k[1] * x - k[3] * y + z[1];
        z[1] = k[2] * x - k[4] * y;
        return y;
    }

    /** RBJ low-pass (lp = true) or high-pass. */
    private double[] biquad(boolean lp, double f, double q) {
        double w = 2 * Math.PI * Math.min(f, 0.45 * mSampleRate) / mSampleRate, cs = Math.cos(w);
        double al = Math.sin(w) / (2 * q), a0 = 1 + al;
        double b0 = (lp ? 1 - cs : 1 + cs) / 2 / a0, b1 = (lp ? 1 - cs : -(1 + cs)) / a0;
        return new double[] {b0, b1, b0, -2 * cs / a0, (1 - al) / a0};
    }
}
