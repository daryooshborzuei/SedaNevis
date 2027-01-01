package io.github.daryooshborzuei.sedanevis;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Records and recognizes, for the keyboard and the floating button: one dictation at a time, which belongs to the one
 * that started it. All methods are for the main thread, which also gets the answers.
 */
final class Dictation {
    enum State { IDLE, STARTING, RECORDING, WORKING }

    enum Problem { NO_PERMISSION, NO_MICROPHONE, MICROPHONE_TAKEN, NO_SPEECH, TOO_SHORT, ENGINE }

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
    /** A dictation that finishes by itself does so after this much silence, */
    private static final int AUTO_MS = 2500;
    /** or when nothing is said for this long. */
    private static final int AUTO_NOTHING_MS = 8000;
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
        final Listener owner;
        final boolean auto;
        volatile boolean stop;
        volatile boolean cancelled;
        volatile boolean failed;
        /** Another app holds the microphone: Android gives silence. */
        volatile boolean silenced;
        volatile int samples;

        Take(Listener owner, boolean auto) {
            this.owner = owner;
            this.auto = auto;
        }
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
    private Take take;
    private State state = State.IDLE;
    volatile float level;

    private Dictation(Context c) {
        context = c;
    }

    /** The state of this one's dictation. */
    State state(Listener l) {
        return take != null && take.owner == l ? state : State.IDLE;
    }

    private void set(Take t, State s) {
        state = s;
        t.owner.onState(s);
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

    /** `auto`: finish when the user falls silent, without waiting for `stop`. */
    void start(Listener owner, boolean auto) {
        if (state != State.IDLE) {
            return;
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            owner.onProblem(Problem.NO_PERMISSION);
            return;
        }
        main.removeCallbacks(unload);
        final Take t = new Take(owner, auto);
        take = t;
        level = 0;
        set(t, State.STARTING);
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
            long look = begun + 500;
            boolean ending = false;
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
                                    set(t, State.RECORDING);
                                }
                            }
                        });
                    }
                    t.samples += n;
                }
                long now = SystemClock.elapsedRealtime();
                if (now >= look) {
                    look = now + 200;
                    if (Build.VERSION.SDK_INT >= 29 && !t.silenced) {
                        AudioRecordingConfiguration c = a.getActiveRecordingConfiguration();
                        t.silenced = c != null && c.isClientSilenced();
                        if (t.silenced) {
                            Log.w(TAG, "the microphone is silenced");
                        }
                    }
                    int quiet = t.auto && !ending ? Native.clipQuiet(t.clip) : 0;
                    ending |= quiet > AUTO_MS || quiet < 0 && now - begun > AUTO_NOTHING_MS;
                    if (ending && !t.stop) {
                        finish(t);
                    }
                }
                if (now - begun > MAX_MS) {
                    finish(t);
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

    /** From the recorder: the dictation ends by itself. */
    private void finish(final Take t) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (take == t) {
                    stop(t.owner);
                }
            }
        });
    }

    /** The user has finished speaking. */
    void stop(Listener owner) {
        State s = state(owner);
        if (s == State.STARTING || s == State.RECORDING) {
            take.stop = true;
            set(take, State.WORKING);
        }
    }

    /** Throws this one's dictation away. */
    void cancel(Listener owner) {
        if (state(owner) != State.IDLE) {
            Take t = take;
            t.cancelled = true;
            take = null;
            keep();
            set(t, State.IDLE);
        }
    }

    private void answer(Take t, String text) {
        if (take != t) {
            return; // cancelled
        }
        take = null;
        keep();
        set(t, State.IDLE);
        if (t.failed) {
            Log.w(TAG, "no microphone");
            t.owner.onProblem(Problem.NO_MICROPHONE);
        } else if (text == null) {
            t.owner.onProblem(Problem.ENGINE);
        } else if (!text.isEmpty()) {
            t.owner.onText(text);
        } else if (t.silenced) {
            t.owner.onProblem(Problem.MICROPHONE_TAKEN);
        } else {
            t.owner.onProblem(t.samples < RATE * 7 / 10 ? Problem.TOO_SHORT : Problem.NO_SPEECH);
        }
    }

    /** Is a space needed between what is before the cursor and a dictated text? */
    static boolean space(CharSequence before) {
        if (before == null || before.length() == 0) {
            return false;
        }
        char c = before.charAt(before.length() - 1);
        return !Character.isWhitespace(c) && "([{«\"'".indexOf(c) < 0;
    }

    /** What went wrong, for the user. */
    static String say(Prefs p, Problem what) {
        switch (what) {
            case NO_PERMISSION:
                return p.tr("اجازهٔ میکروفون لازم است", "The microphone permission is needed");
            case NO_MICROPHONE:
                return p.tr("میکروفون در دسترس نیست", "The microphone is not available");
            case MICROPHONE_TAKEN:
                return p.tr("صدایی از میکروفون نرسید؛ شاید برنامهٔ دیگری آن را گرفته است", "No sound from the microphone; another app may be using it");
            case ENGINE:
                return p.tr("خطا در تشخیص گفتار", "Speech recognition failed");
            default:
                return p.tr("گفتاری شنیده نشد؛ دوباره امتحان کنید", "No speech was heard; try again");
        }
    }
}
