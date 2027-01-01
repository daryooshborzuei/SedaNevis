package io.github.daryooshborzuei.sedanevis;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Records and recognizes. All methods are for the main thread, which also gets the answers. */
final class Dictation {
    enum State { IDLE, STARTING, RECORDING, WORKING }

    enum Problem { NO_PERMISSION, NO_MICROPHONE, NO_SPEECH, TOO_SHORT, ENGINE }

    interface Listener {
        void onState(State s);

        void onText(String text);

        void onProblem(Problem p);
    }

    private static final String TAG = "SedaNevis";
    private static final int RATE = 16000;
    /** Recorded after the release, so that the end of the last word is not cut off. */
    private static final int TAIL_MS = 200;
    private static final int MAX_MS = 10 * 60 * 1000;
    /** The models take about 200 MB: give it back when they have not been used for a while. */
    private static final int KEEP_MS = 5 * 60 * 1000;

    /** Instead of the microphone, in the tests. */
    static volatile short[] testAudio;

    private static Dictation instance;

    static Dictation get(Context c) {
        if (instance == null) {
            instance = new Dictation(c.getApplicationContext());
        }
        return instance;
    }

    private final class Take {
        final long clip = Native.clipNew();
        final CountDownLatch recorded = new CountDownLatch(1);
        volatile boolean stop;
        volatile boolean cancelled;
        volatile boolean failed;
        volatile int samples;
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable unload = new Runnable() {
        @Override
        public void run() {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    Native.free(engine);
                    engine = 0;
                }
            });
        }
    };
    /** Belongs to the worker thread. */
    private long engine;
    private Listener listener;
    private Take take;
    private State state = State.IDLE;
    volatile float level;

    private Dictation(Context c) {
        context = c;
    }

    void listen(Listener l) {
        listener = l;
    }

    void unlisten(Listener l) {
        if (listener == l) {
            cancel();
            listener = null;
        }
    }

    State state() {
        return state;
    }

    private void set(State s) {
        state = s;
        if (listener != null) {
            listener.onState(s);
        }
    }

    /** Loads the models ahead, while the user gets ready to speak. */
    void prepare() {
        keep();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    load();
                } catch (Exception e) {
                    Log.e(TAG, "load", e);
                }
            }
        });
    }

    private void keep() {
        main.removeCallbacks(unload);
        main.postDelayed(unload, KEEP_MS);
    }

    private void load() throws Exception {
        if (engine != 0) {
            return;
        }
        String[] names = {"fa", "en", "vad", "lid"};
        AssetFileDescriptor[] f = new AssetFileDescriptor[4];
        int[] fds = new int[4];
        long[] at = new long[4];
        long[] len = new long[4];
        try {
            for (int i = 0; i < 4; i++) {
                f[i] = context.getAssets().openFd(names[i] + ".model");
                fds[i] = f[i].getParcelFileDescriptor().getFd();
                at[i] = f[i].getStartOffset();
                len[i] = f[i].getLength();
            }
            engine = Native.load(fds, at, len);
        } finally {
            for (AssetFileDescriptor a : f) {
                if (a != null) {
                    a.close();
                }
            }
        }
    }

    void start() {
        if (state != State.IDLE) {
            return;
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            problem(Problem.NO_PERMISSION);
            return;
        }
        main.removeCallbacks(unload);
        final Take t = new Take();
        take = t;
        level = 0;
        set(State.STARTING);
        Thread r = new Thread("recorder") {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                try {
                    record(t);
                } catch (RuntimeException e) {
                    Log.e(TAG, "record", e);
                    t.failed = true;
                }
                Native.clipEnd(t.clip, t.cancelled);
                t.recorded.countDown();
            }
        };
        r.start();
        final Prefs p = new Prefs(context);
        final String lang = p.lang();
        final String words = p.words();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String text = null;
                try {
                    load();
                    String s = Native.run(engine, t.clip, lang, words);
                    text = s.substring(s.indexOf('\t') + 1).trim();
                } catch (Exception e) {
                    Log.e(TAG, "recognize", e);
                }
                try {
                    t.recorded.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                Native.clipFree(t.clip);
                final String answer = text;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        answer(t, answer);
                    }
                });
            }
        });
    }

    private void record(final Take t) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord a = null;
        // pauses music meanwhile
        am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE);
        try {
            a = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            if (a.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord is not initialized");
                t.failed = true;
                return;
            }
            a.startRecording();
            short[] buf = new short[RATE / 25];
            long begun = SystemClock.elapsedRealtime();
            long stopAt = 0;
            while (!t.cancelled) {
                int n = a.read(buf, 0, buf.length);
                if (testAudio != null && n > 0) {
                    Arrays.fill(buf, (short) 0);
                    System.arraycopy(testAudio, Math.min(t.samples, testAudio.length), buf, 0, Math.max(0, Math.min(n, testAudio.length - t.samples)));
                }
                if (n < 0) {
                    Log.w(TAG, "AudioRecord.read: " + n);
                    t.failed = t.samples == 0;
                    return;
                }
                if (n > 0) {
                    level = Native.clipPush(t.clip, buf, n);
                    if (t.samples == 0) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (take == t && state == State.STARTING) {
                                    set(State.RECORDING);
                                }
                            }
                        });
                    }
                    t.samples += n;
                }
                long now = SystemClock.elapsedRealtime();
                if (now - begun > MAX_MS) {
                    return;
                }
                if (t.stop) {
                    stopAt = stopAt == 0 ? now + TAIL_MS : stopAt;
                    if (now >= stopAt) {
                        return;
                    }
                }
            }
        } finally {
            if (a != null) {
                a.release();
            }
            am.abandonAudioFocus(null);
        }
    }

    /** The user has finished speaking. */
    void stop() {
        if (take != null && (state == State.STARTING || state == State.RECORDING)) {
            take.stop = true;
            set(State.WORKING);
        }
    }

    /** Throws the dictation away. */
    void cancel() {
        if (take != null) {
            take.cancelled = true;
            take = null;
            keep();
            set(State.IDLE);
        }
    }

    private void answer(Take t, String text) {
        if (take != t) {
            return; // cancelled
        }
        take = null;
        keep();
        set(State.IDLE);
        if (t.failed) {
            problem(Problem.NO_MICROPHONE);
            Log.w(TAG, "no microphone");
        } else if (text == null) {
            problem(Problem.ENGINE);
        } else if (text.isEmpty()) {
            problem(t.samples < RATE * 7 / 10 ? Problem.TOO_SHORT : Problem.NO_SPEECH);
        } else if (listener != null) {
            listener.onText(text);
        }
    }

    private void problem(Problem p) {
        if (listener != null) {
            listener.onProblem(p);
        }
    }
}
