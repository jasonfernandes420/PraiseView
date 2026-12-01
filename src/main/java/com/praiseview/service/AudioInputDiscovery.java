package com.praiseview.service;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/** Lists OS audio capture devices and opens one selected input for a YouTube stream. */
public final class AudioInputDiscovery {
    private AudioInputDiscovery() { }

    public record AudioInput(String id, String name) {
        @Override public String toString() { return name; }
    }

    public record OpenAudioInput(TargetDataLine line, AudioFormat format) implements AutoCloseable {
        @Override public void close() { line.close(); }
    }

    public static List<AudioInput> discover() {
        List<AudioInput> inputs = new ArrayList<>();
        for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
            try {
                Mixer mixer = AudioSystem.getMixer(mixerInfo);
                boolean captureCapable = false;
                for (Line.Info lineInfo : mixer.getTargetLineInfo()) {
                    if (lineInfo instanceof DataLine.Info dataLineInfo
                            && TargetDataLine.class.isAssignableFrom(dataLineInfo.getLineClass())) {
                        captureCapable = true;
                        break;
                    }
                }
                if (captureCapable) {
                    String id = mixerInfo.getName();
                    String label = id + (mixerInfo.getDescription().isBlank()
                            ? "" : " · " + mixerInfo.getDescription());
                    inputs.add(new AudioInput(id, label));
                }
            } catch (Exception ignored) { }
        }
        return List.copyOf(inputs);
    }

    public static OpenAudioInput open(String mixerName) throws LineUnavailableException {
        if (mixerName == null || mixerName.isBlank()) return null;
        Mixer.Info mixerInfo = null;
        for (Mixer.Info candidate : AudioSystem.getMixerInfo()) {
            if (mixerName.equals(candidate.getName())) {
                mixerInfo = candidate;
                break;
            }
        }
        if (mixerInfo == null) throw new LineUnavailableException("The selected audio input is no longer available.");

        Mixer mixer = AudioSystem.getMixer(mixerInfo);
        AudioFormat[] formats = {
                new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, 44_100, 16, 2, 4, 44_100, false),
                new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, 44_100, 16, 1, 2, 44_100, false),
                new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, 48_000, 16, 2, 4, 48_000, false),
                new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, 48_000, 16, 1, 2, 48_000, false)
        };
        for (AudioFormat format : formats) {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            if (!mixer.isLineSupported(info)) continue;
            try {
                TargetDataLine line = (TargetDataLine) mixer.getLine(info);
                line.open(format);
                return new OpenAudioInput(line, format);
            } catch (LineUnavailableException ignored) { }
        }
        throw new LineUnavailableException("The selected audio input does not support 44.1 kHz or 48 kHz PCM capture.");
    }
}
