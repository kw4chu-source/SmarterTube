package com.liskovsoft.smartyoutubetv2.common.mod;

import android.util.Log;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.audio.BaseAudioProcessor;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * MOD: "Compressor &amp; Wider 1.1" in the pcm chain of the player, bit-exact with the Winamp plugin
 * ({@link CwDsp}). One input buffer of the decoder = one ModifySamples() call of the original (the
 * original's look-ahead does not cross calls, as in Winamp).<br/>
 * Always in the chain for mono/stereo 16 bit pcm, so it can be switched on and off while playing.
 * Off = samples copied as is and the state is kept, like the plugin's enable box.
 * Not used for passthrough and multichannel audio.
 */
public class AudioFxProcessor extends BaseAudioProcessor {
    private static final String TAG = AudioFxProcessor.class.getSimpleName();
    private static final long MAX_DUMP_BYTES = 48_000L * 4 * 120; // ~2 min stereo 48 kHz
    private final AudioFx mAudioFx;
    private CwDsp mDsp;
    private CwDsp.Params mParams;
    private int mPresetSerial;
    private short[] mSamples = new short[0];
    private byte[] mBytes = new byte[0];
    // debug: pcm dump for the null test, see AudioFx#getDumpDir()
    private OutputStream mDumpIn;
    private OutputStream mDumpOut;
    private PrintWriter mDumpBlocks;
    private long mDumpBytes;

    public AudioFxProcessor(AudioFx audioFx) {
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
        CwDsp dsp = getDsp();

        if (state.presetSerial != mPresetSerial) {
            mPresetSerial = state.presetSerial;
            mParams = state.params;
            dsp.applyPreset(mParams); // a preset was chosen: gain back to 1, like the original
        } else if (state.params != mParams) {
            mParams = state.params;
            dsp.setParams(mParams);
        }

        if (!mParams.enabled || size % (2 * channelCount) != 0) {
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

        if (mDumpIn != null) {
            dump(mDumpIn, inputBuffer, size);
        }

        inputBuffer.position(inputBuffer.limit());

        dsp.process(samples, 0, count / channelCount);

        output.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count);
        output.limit(size);

        if (mDumpOut != null) {
            dump(mDumpOut, output, size);
            mDumpBlocks.println(count / channelCount);
            mDumpBytes += size;
            if (mDumpBytes > MAX_DUMP_BYTES) {
                closeDump();
            }
        }
    }

    private CwDsp getDsp() {
        if (mDsp == null) {
            mDsp = new CwDsp(sampleRateHz, channelCount);
            mParams = null;
            mPresetSerial = Integer.MIN_VALUE; // apply the current settings with gain 1
        }

        return mDsp;
    }

    @Override
    protected void onFlush() {
        // A seek keeps the gain and the filter state (Winamp never resets them either).
        // Rate/channels are fixed per instance, so a new format gets a new one.
        if (mDsp != null && (mDsp.getSampleRate() != sampleRateHz || mDsp.getChannels() != channelCount)) {
            mDsp = null;
        }

        if (mDumpOut == null && isActive() && mAudioFx.getDumpDir() != null) {
            mDsp = null; // the dump starts from a fresh state, so it can be replayed through the original
            openDump(mAudioFx.getDumpDir());
        }
    }

    @Override
    protected void onReset() {
        mDsp = null;
        closeDump();
    }

    private void dump(OutputStream out, ByteBuffer buffer, int size) {
        if (mBytes.length < size) {
            mBytes = new byte[size];
        }

        int position = buffer.position();
        buffer.get(mBytes, 0, size);
        buffer.position(position);

        try {
            out.write(mBytes, 0, size);
        } catch (IOException e) {
            Log.e(TAG, "dump", e);
            closeDump();
        }
    }

    private void openDump(File dir) {
        try {
            String name = "cw_" + System.currentTimeMillis();
            CwDsp.Params p = mAudioFx.getState().params;
            mDumpIn = new BufferedOutputStream(new FileOutputStream(new File(dir, name + "_in.pcm")), 1 << 16);
            mDumpOut = new BufferedOutputStream(new FileOutputStream(new File(dir, name + "_out.pcm")), 1 << 16);
            mDumpBlocks = new PrintWriter(new File(dir, name + "_blocks.txt"));
            mDumpBlocks.println("# srate=" + sampleRateHz + " nch=" + channelCount + " params=" + p.stereoWidth + "," + p.treble
                    + "," + p.ampMax + "," + p.ampUp + "," + p.ampDown + "," + p.threshold
                    + " scaled=" + (p.srateScaling ? 1 : 0) + " fix=" + (p.fixOverflow ? 1 : 0));
            mDumpBytes = 0;
            Log.d(TAG, "dumping pcm to " + dir + "/" + name);
        } catch (IOException e) {
            Log.e(TAG, "dump", e);
            closeDump();
        }
    }

    private void closeDump() {
        try {
            if (mDumpIn != null) {
                mDumpIn.close();
            }
            if (mDumpOut != null) {
                mDumpOut.close();
            }
        } catch (IOException e) {
            Log.e(TAG, "dump", e);
        }

        if (mDumpBlocks != null) {
            mDumpBlocks.close();
        }

        mDumpIn = mDumpOut = null;
        mDumpBlocks = null;
    }
}
