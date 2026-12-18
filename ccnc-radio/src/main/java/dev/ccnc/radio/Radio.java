package dev.ccnc.radio;

import java.util.Locale;

/** Tuner model and the backend that feeds it. */
final class Radio {
    private Radio() {}

    // Band ids as the unit's radio service takes them (MicomRadioConstants: AM1 0x71, FM1 -0x7f, FM2 -0x7e).
    static final int AM1 = 0x71, FM1 = -0x7f, FM2 = -0x7e;

    /**
     * Favourite kinds, numbered like the stock radio's preset table (HKMC_RadioNA RadioContract.Presets.band:
     * 1 AM, 2 FM, 3 SiriusXM). The car's MicomRadioStatus.mBand uses the same 1 / 2 for AM / FM.
     */
    static final int KIND_AM = 1, KIND_FM = 2, KIND_SXM = 3;

    /** AM, whichever numbering the band comes in (status 1 on the car, AM1 0x71 as the service takes it). */
    static boolean isAm(int band) { return band == AM1 || band == KIND_AM; }

    /** A favourite: an FM/AM station ({@link #value} in dial units: FM 0.01 MHz, AM kHz) or a SiriusXM channel. */
    static final class Preset {
        int number;             // 1.. position in the list
        int kind = KIND_FM;
        int value;              // FM 0.01 MHz (8750..10790), AM kHz, SiriusXM channel number
        String name = "";
        /** Came from the stock radio's own preset list (read from its provider). */
        boolean stock;

        boolean isSxm() { return kind == KIND_SXM; }
        boolean isAm() { return kind == KIND_AM; }
        String key() { return kind + ":" + value; }
    }

    static final class State {
        int band = FM1;
        int frequency;          // raw, as the service reports it
        int preset;             // 0 = none
        int signal;
        boolean stereo, af, step50;
        String station = "";    // RDS PS
        /** The station name the car's own now-playing feed gives (com.hkmc.radio.widgetupdate), for feedFreq. */
        String feedName = "";
        int feedFreq = -1;
        /** The tuner has reported a signal level above 0 at least once: only then does 0 mean "No Signal". */
        boolean signalSeen;
        String text = "";       // RDS RadioText
        boolean live;           // true once real data has arrived
        String error;
        /** HD Radio album art for the station playing (no station logo): shown when there's no logo. */
        android.graphics.Bitmap albumArt;
        int albumArtUnits;
    }

    interface Listener { void onRadio(State s); }

    interface Backend {
        void start(Listener l);
        void stop();
        void seek(boolean up);
        void band(int band);
        /**
         * The band that plays, from the car itself (the mode service, or the band key the driver just pressed): shown
         * at once, and for {@code holdMs} a status or now-playing update of the other band doesn't take the screen back.
         */
        void follow(boolean am, long holdMs);
        void selectPreset(Preset p);
        void tune(int raw);
        boolean isDemo();
    }

    static String bandName(int b) { return isAm(b) ? "AM" : b == FM2 ? "FM2" : "FM"; }

    /** Raw frequency -> dial units (FM 0.01 MHz, AM kHz), whatever unit the service reports FM in. */
    static int units(int band, int raw) {
        if (raw <= 0) return 0;
        if (isAm(band)) return raw;
        return raw >= 70000 ? raw / 10 : raw >= 7000 ? raw : raw >= 700 ? raw * 10 : raw * 100;
    }

    /** Dial units -> the raw value the service takes, in the unit it reports ({@code sampleRaw}: the current frequency). */
    static int raw(boolean am, int units, int sampleRaw) {
        if (am) return units;
        return sampleRaw > 0 && sampleRaw < 7000 ? units / 10 : units; // the car reports FM in 0.01 MHz (10350)
    }

    /**
     * Formats the raw frequency. From MicomRadioConstants on this unit: FM runs 875..1080 in 0.1 MHz
     * units (FM_HIGH = 0x438 = 1080, 0.2 MHz step) and AM up to 1620 kHz (AM_HIGH = 0x654). The wider
     * ranges (10 kHz or kHz units) are kept as a fallback for other builds.
     */
    static String freq(int band, int raw) {
        if (raw <= 0) return "--.-";
        if (isAm(band)) return String.valueOf(raw);
        double mhz = raw >= 70000 ? raw / 1000.0 : raw >= 7000 ? raw / 100.0 : raw / 10.0;
        return String.format(Locale.US, "%.1f", mhz);
    }

    /** A favourite's dial label: "97.7 FM", "1010 AM", "SiriusXM 2". */
    static String label(Preset p) {
        if (p.isSxm()) return "SiriusXM " + p.value;
        if (p.isAm()) return p.value + " AM";
        return String.format(Locale.US, "%.1f FM", p.value / 100f);
    }

    static String unit(int band) { return isAm(band) ? "kHz" : "MHz"; }
}
