package com.liskovsoft.smartyoutubetv2.common.mod;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.audio.BaseAudioProcessor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * MOD: restoration ({@link HfxDsp}: HF reconstruction with cutoff detection, pseudo-stereo) in the
 * pcm chain, placed before {@link AudioFxProcessor}. Always in the chain for mono/stereo 16 bit pcm,
 * so it can be changed while playing (read from {@link AudioFx#getState()} on every buffer).
 * Both off = samples copied as is.
 */
public class HfxProcessor extends BaseAudioProcessor {
    private final AudioFx mAudioFx;
    private HfxDsp mDsp;
    private short[] mSamples = new short[0];

    public HfxProcessor(AudioFx audioFx) {
        mAudioFx = audioFx;
    }

    @Override
    public boolean configure(int sampleRateHz, int channelCount, @C.Encoding int encoding) throws UnhandledFormatException {
        if (encoding != C.ENCODING_PCM_16BIT) {
            throw new UnhandledFormatException(sampleRateHz, channelCount, encoding);
        }

        return setInputFormat(sampleRateHz, channelCount, encoding);
    }

    @Override
    public boolean isActive() {
        return super.isActive() && (channelCount == 1 || channelCount == 2);
    }

    @Override
    public void queueInput(ByteBuffer inputBuffer) {
        int size = inputBuffer.remaining();

        if (size == 0) {
            return;
        }

        ByteBuffer output = replaceOutputBuffer(size);
        AudioFx.State state = mAudioFx.getState();
        HfxDsp dsp = getDsp();

        if (state.hfxLevel != dsp.getLevel() || state.stereoize != dsp.isStereoize()) {
            if (!dsp.isActive()) {
                dsp.reset(); // stale filter state from before it was switched off
            }
            dsp.setLevel(state.hfxLevel);
            dsp.setStereoize(state.stereoize);
        }

        if (!dsp.isActive() || size % (2 * channelCount) != 0) {
            output.put(inputBuffer);
            output.flip();
            return;
        }

        int count = size / 2;

        if (mSamples.length < count) {
            mSamples = new short[count];
        }

        short[] samples = mSamples;
        inputBuffer.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples, 0, count);
        inputBuffer.position(inputBuffer.limit());

        dsp.process(samples, 0, count / channelCount);

        output.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count);
        output.limit(size);
    }

    private HfxDsp getDsp() {
        if (mDsp == null || mDsp.getSampleRate() != sampleRateHz || mDsp.getChannels() != channelCount) {
            mDsp = new HfxDsp(sampleRateHz, channelCount); // new format = new video: cutoff detected again
        }

        return mDsp;
    }

    @Override
    protected void onFlush() {
        if (mDsp != null) {
            mDsp.reset(); // no point keeping filter state of another position
            mDsp.resetDetection(); // a flush may also mean another video with the same format
        }
    }

    @Override
    protected void onReset() {
        mDsp = null;
    }
}
