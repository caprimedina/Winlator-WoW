package com.winlator.alsaserver;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import com.winlator.contentdialog.AudioDriverConfigDialog;
import com.winlator.core.KeyValueSet;
import com.winlator.math.Mathf;
import com.winlator.sysvshm.SysVSharedMemory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class ALSAClient {
    public static final boolean USE_SHARED_MEMORY = true;
    public static final byte BUFFER_OFFSET = 4;
    public enum DataType {
        U8(1), S16LE(2), S16BE(2), FLOATLE(4), FLOATBE(4);
        public final byte byteCount;

        DataType(int byteCount) {
            this.byteCount = (byte)byteCount;
        }
    }
    private DataType dataType = DataType.U8;
    private AudioTrack audioTrack = null;
    private byte channels = 2;
    private int sampleRate = 0;
    private long position;
    private int bufferSize;
    private byte frameBytes;
    private int previousUnderrunCount = 0;
    private int bufferCapacity;
    private int trackBufferFrames;
    private static final int MAX_START_LATENCY_MILLIS = 40;
    private ByteBuffer sharedBuffer;
    private ByteBuffer auxBuffer;
    protected final Options options;
    private static short framesPerBuffer = 256;

    public static class Options {
        public short latencyMillis = AudioDriverConfigDialog.DEFAULT_LATENCY_MILLIS;
        public byte performanceMode = AudioTrack.PERFORMANCE_MODE_LOW_LATENCY;
        public float volume = AudioDriverConfigDialog.DEFAULT_VOLUME;

        public static Options fromKeyValueSet(KeyValueSet config) {
            if (config == null || config.isEmpty()) return new Options();
            Options options = new Options();
            switch (config.get("performanceMode")) {
                case "0" :
                    options.performanceMode = AudioTrack.PERFORMANCE_MODE_NONE;
                    break;
                case "1" :
                    options.performanceMode = AudioTrack.PERFORMANCE_MODE_LOW_LATENCY;
                    break;
                case "2" :
                    options.performanceMode = AudioTrack.PERFORMANCE_MODE_POWER_SAVING;
                    break;
            }

            options.volume = config.getFloat("volume", AudioDriverConfigDialog.DEFAULT_VOLUME);
            options.latencyMillis = (short)config.getInt("latencyMillis", AudioDriverConfigDialog.DEFAULT_LATENCY_MILLIS);
            return options;
        }
    }

    public ALSAClient(Options options) {
        this.options = options;
    }

    public void release() {
        if (sharedBuffer != null) {
            SysVSharedMemory.unmapSHMSegment(sharedBuffer, sharedBuffer.capacity());
            sharedBuffer = null;
        }

        releaseAudioTrack();
    }

    private void releaseAudioTrack() {
        if (audioTrack == null) return;

        try {
            audioTrack.pause();
            audioTrack.flush();
        }
        catch (Exception ignored) {}

        try {
            audioTrack.release();
        }
        catch (Exception ignored) {}

        audioTrack = null;
    }

    public static int getPCMEncoding(DataType dataType) {
        switch (dataType) {
            case U8:
                return AudioFormat.ENCODING_PCM_8BIT;
            case S16LE:
            case S16BE:
                return AudioFormat.ENCODING_PCM_16BIT;
            case FLOATLE:
            case FLOATBE:
                return AudioFormat.ENCODING_PCM_FLOAT;
            default:
                return AudioFormat.ENCODING_DEFAULT;
        }
    }

    public static int getChannelConfig(int channels) {
        return channels <= 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
    }

    public void prepare() {
        position = 0;
        previousUnderrunCount = 0;
        frameBytes = (byte)(channels * dataType.byteCount);
        release();

        if (!isValidBufferSize()) return;

        createAudioTrack();
    }

    private boolean createAudioTrack() {
        releaseAudioTrack();

        if (!isValidBufferSize() || sampleRate <= 0) return false;

        AudioFormat format = new AudioFormat.Builder()
            .setEncoding(getPCMEncoding(dataType))
            .setSampleRate(sampleRate)
            .setChannelMask(getChannelConfig(channels))
            .build();

        try {
            audioTrack = new AudioTrack.Builder()
                .setPerformanceMode(options.performanceMode)
                .setAudioFormat(format)
                .setBufferSizeInBytes(getBufferSizeInBytes())
                .build();
        }
        catch (Exception e) {
            audioTrack = null;
            return false;
        }

        if (audioTrack.getState() != AudioTrack.STATE_INITIALIZED) {
            releaseAudioTrack();
            return false;
        }

        bufferCapacity = audioTrack.getBufferCapacityInFrames();
        int startFrames = Math.max(bufferSize, sampleRate * MAX_START_LATENCY_MILLIS / 1000);
        trackBufferFrames = audioTrack.getBufferSizeInFrames();
        if (trackBufferFrames > startFrames) trackBufferFrames = audioTrack.setBufferSizeInFrames(startFrames);
        if (bufferCapacity > 0 && trackBufferFrames > bufferCapacity) trackBufferFrames = bufferCapacity;

        if (options.volume != 1.0f) {
            try {
                audioTrack.setVolume(options.volume);
            }
            catch (Exception ignored) {}
        }

        try {
            audioTrack.play();
        }
        catch (Exception ignored) {}

        return true;
    }

    private boolean recreateAudioTrack() {
        return createAudioTrack();
    }

    public void start() {
        if (audioTrack == null) return;

        try {
            if (audioTrack.getState() != AudioTrack.STATE_INITIALIZED) {
                recreateAudioTrack();
                return;
            }

            if (audioTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) audioTrack.play();
        }
        catch (Exception ignored) {}
    }

    public void stop() {
        if (audioTrack != null) {
            try {
                audioTrack.stop();
                audioTrack.flush();
            }
            catch (Exception ignored) {}
        }
    }

    public void pause() {
        if (audioTrack != null) {
            try {
                audioTrack.pause();
            }
            catch (Exception ignored) {}
        }
    }

    public void drain() {
        if (audioTrack != null) {
            try {
                audioTrack.flush();
            }
            catch (Exception ignored) {}
        }
    }

    public void writeDataToTrack(ByteBuffer data) {
        if (dataType == DataType.S16LE || dataType == DataType.FLOATLE) {
            data.order(ByteOrder.LITTLE_ENDIAN);
        }
        else if (dataType == DataType.S16BE || dataType == DataType.FLOATBE) {
            data.order(ByteOrder.BIG_ENDIAN);
        }

        if (audioTrack == null) return;

        data.position(0);
        int retries = 0;

        while (data.position() < data.limit()) {
            int positionBeforeWrite = data.position();
            int bytesWritten;

            try {
                bytesWritten = audioTrack.write(data, data.remaining(), AudioTrack.WRITE_BLOCKING);
            }
            catch (Exception e) {
                if (retries++ == 0 && recreateAudioTrack()) continue;
                break;
            }

            if (bytesWritten < 0) {
                if (retries++ == 0 && recreateAudioTrack()) continue;
                break;
            }

            increaseBufferSizeIfUnderrunOccurs();

            // Avoid an infinite loop if the track accepts no data at all.
            if (data.position() == positionBeforeWrite) break;
        }

        position += Math.max(0, data.position());
        data.rewind();
    }

    private void increaseBufferSizeIfUnderrunOccurs() {
        if (audioTrack == null) return;

        final int underrunCount;
        try {
            underrunCount = audioTrack.getUnderrunCount();
        }
        catch (Exception e) {
            return;
        }

        if (underrunCount > previousUnderrunCount) {
            previousUnderrunCount = underrunCount;
            if (trackBufferFrames < bufferCapacity) {
                trackBufferFrames = audioTrack.setBufferSizeInFrames(Math.min(trackBufferFrames + framesPerBuffer, bufferCapacity));
            }
        }
    }

    public int pointer() {
        if (audioTrack == null || frameBytes <= 0) return 0;

        // The guest ALSA plugin always reads the pointer as an unsigned 32-bit
        // frame counter, so keep the internal counter wide and truncate only
        // when handing the value over. This prevents the pointer from going
        // negative after ~2^31 bytes (about 3.1 h of 48 kHz stereo S16 audio).
        return (int)(position / frameBytes);
    }

    public void setDataType(DataType dataType) {
        this.dataType = dataType;
    }

    public void setChannels(int channels) {
        this.channels = (byte)channels;
    }

    public void setSampleRate(int sampleRate) {
        this.sampleRate = sampleRate;
    }

    public void setBufferSize(int bufferSize) {
        this.bufferSize = bufferSize;
    }

    public ByteBuffer getSharedBuffer() {
        return sharedBuffer;
    }

    public void setSharedBuffer(ByteBuffer sharedBuffer) {
        if (sharedBuffer != null) {
            auxBuffer = ByteBuffer.allocateDirect(getBufferSizeInBytes()).order(ByteOrder.LITTLE_ENDIAN);
            this.sharedBuffer = sharedBuffer.order(ByteOrder.LITTLE_ENDIAN);
        }
        else {
            auxBuffer = null;
            this.sharedBuffer = null;
        }
    }

    public ByteBuffer getAuxBuffer() {
        return auxBuffer;
    }

    public DataType getDataType() {
        return dataType;
    }

    public byte getChannels() {
        return channels;
    }

    public int getSampleRate() {
        return sampleRate;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    public int getBufferSizeInBytes() {
        return bufferSize * frameBytes;
    }

    public static int bufferSizeToLatencyMillis(int bufferSizeInBytes, int channels, DataType dataType, int sampleRate) {
        byte frameBytes = (byte)(channels * dataType.byteCount);
        float bufferSize = (float)bufferSizeInBytes / frameBytes;
        return (int)((bufferSize / sampleRate) * 1000);
    }

    public static int latencyMillisToBufferSize(int latencyMillis, int channels, DataType dataType, int sampleRate) {
        byte frameBytes = (byte)(channels * dataType.byteCount);
        int bufferSize = (int)Mathf.roundTo((latencyMillis * sampleRate) / 1000.0f, framesPerBuffer, false);
        return bufferSize * frameBytes;
    }

    private boolean isValidBufferSize() {
        return ((bufferSize % frameBytes) == 0) && bufferSize > 0;
    }

    public static void assignFramesPerBuffer(Context context) {
        try {
            AudioManager am = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            String framesPerBufferStr = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER);
            framesPerBuffer = Short.parseShort(framesPerBufferStr);
            if (framesPerBuffer == 0) framesPerBuffer = 256;
        }
        catch (Exception e) {
            framesPerBuffer = 256;
        }
    }
}
