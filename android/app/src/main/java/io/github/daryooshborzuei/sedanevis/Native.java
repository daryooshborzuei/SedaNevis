package io.github.daryooshborzuei.sedanevis;

/** The speech engine (android/native). */
final class Native {
    static {
        System.loadLibrary("sedanevis");
    }

    private Native() {}

    /** Files fa, en, vad, lid as descriptor, offset and length. Throws IllegalStateException. */
    static native long load(int[] fds, long[] offsets, long[] lengths);

    static native void free(long engine);

    static native long clipNew();

    /** Adds 16 kHz mono samples; returns their loudness, 0..1. */
    static native float clipPush(long clip, short[] pcm, int n);

    /** Milliseconds of silence since the last speech; -1 while none was heard. */
    static native int clipQuiet(long clip);

    static native void clipEnd(long clip, boolean cancelled);

    static native void clipFree(long clip);

    /** "fa" or "en", a tab and the text. Throws IllegalStateException. */
    static native String run(long engine, long clip, String lang, String words);
}
