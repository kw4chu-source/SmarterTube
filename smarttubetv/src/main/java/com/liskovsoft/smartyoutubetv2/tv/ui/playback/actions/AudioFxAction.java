package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * MOD: audio enhancer. Click: on/off. Long click: the list of the presets.
 */
public class AudioFxAction extends TwoStateAction {
    public AudioFxAction(Context context) {
        super(context, R.id.action_audio_fx, R.drawable.action_audio_fx);

        String label = context.getString(R.string.mod_audio_fx);
        String[] labels = new String[2];
        labels[INDEX_OFF] = label;
        labels[INDEX_ON] = label;
        setLabels(labels);
    }
}
