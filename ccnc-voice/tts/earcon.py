#!/usr/bin/env python3
"""
ccNC Voice's two short sounds, synthesised here (nothing sampled): build.sh writes them into the app's assets.

    earcon.py <out dir>        writes listen.pcm and done.pcm (and .wav copies to listen to, when --wav is given)

listen: Voice has started listening. Two soft bell-like notes a fifth apart, rising (F#5, then C#6 105 ms later), each
        with a slow-ish attack, a quiet octave and twelfth above, and a slightly detuned twin for shimmer; then a short
        room tail. About 420 ms, peak -12 dBFS (speech from the bank peaks near 0 dBFS, so it sits under the voice).
done:   it has stopped listening. The same two notes falling, shorter and quieter (-16 dBFS).

Format: 24 kHz mono 16-bit little-endian, no header (Earcon.java plays it with AudioTrack as is).
"""
import math
import os
import struct
import sys

RATE = 24000


def note(out, f, start, amp, tau, attack=0.014):
    """A bell-like note added into out at start (s): partials 1, 2 and 3 with a 0.3 % detuned twin of the first."""
    s0 = int(start * RATE)
    partials = [(f, 1.0), (f * 1.003, 0.35), (2 * f, 0.22), (3 * f, 0.06)]
    for i in range(s0, len(out)):
        t = (i - s0) / RATE
        env = (0.5 - 0.5 * math.cos(math.pi * t / attack)) if t < attack else math.exp(-(t - attack) / tau)
        if env < 1e-4 and t > attack:
            break
        v = 0.0
        for pf, pa in partials:
            # the upper partials die away faster, as on a struck bell
            v += pa * math.sin(2 * math.pi * pf * t) * (env if pf < 1.5 * f else env ** 1.8)
        out[i] += amp * v


def room(dry, wet=0.24):
    """A small, soft room: four feedback combs into two allpasses (Schroeder), mixed under the dry sound."""
    def comb(x, ms, g, damp=0.35):
        d = int(ms * RATE / 1000)
        y = [0.0] * len(x)
        buf = [0.0] * d
        lp = 0.0
        for i, v in enumerate(x):
            o = buf[i % d]
            lp = o * (1 - damp) + lp * damp   # high frequencies fade in the tail
            buf[i % d] = v + g * lp
            y[i] = o
        return y

    def allpass(x, ms, g=0.7):
        d = int(ms * RATE / 1000)
        y = [0.0] * len(x)
        buf = [0.0] * d
        for i, v in enumerate(x):
            b = buf[i % d]
            o = -v + b
            buf[i % d] = v + g * o
            y[i] = o
        return y

    combs = [comb(dry, ms, g) for ms, g in ((29.7, 0.70), (37.1, 0.68), (41.1, 0.66), (43.7, 0.64))]
    mix = [sum(c[i] for c in combs) / 4 for i in range(len(dry))]
    tail = allpass(allpass(mix, 5.0), 1.7)
    return [d + wet * t for d, t in zip(dry, tail)]


def render(notes, length, peak_db):
    out = [0.0] * int(length * RATE)
    for f, start, amp, tau in notes:
        note(out, f, start, amp, tau)
    out = room(out)
    # a short fade at both ends: no click
    fade_in, fade_out = int(0.002 * RATE), int(0.06 * RATE)
    for i in range(fade_in):
        out[i] *= i / fade_in
    for i in range(fade_out):
        out[-1 - i] *= i / fade_out
    peak = max(abs(v) for v in out) or 1.0
    k = 10 ** (peak_db / 20) / peak
    return [int(max(-32768, min(32767, round(v * k * 32767)))) for v in out]


F_LOW, F_HIGH = 739.99, 1108.73   # F#5, C#6

SOUNDS = {
    "listen": render([(F_LOW, 0.0, 0.8, 0.13), (F_HIGH, 0.105, 1.0, 0.16)], 0.42, -12.0),
    "done": render([(F_HIGH, 0.0, 0.8, 0.10), (F_LOW, 0.085, 0.9, 0.12)], 0.32, -16.0),
}


def main(out_dir, wav=False):
    os.makedirs(out_dir, exist_ok=True)
    for name, pcm in SOUNDS.items():
        data = struct.pack("<%dh" % len(pcm), *pcm)
        with open(os.path.join(out_dir, name + ".pcm"), "wb") as f:
            f.write(data)
        if wav:
            with open(os.path.join(out_dir, name + ".wav"), "wb") as f:
                f.write(b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " + struct.pack("<IHHIIHH", 16, 1, 1, RATE, RATE * 2, 2, 16)
                        + b"data" + struct.pack("<I", len(data)) + data)
        print("earcon: %s %d ms" % (name, len(pcm) * 1000 // RATE))


if __name__ == "__main__":
    main(sys.argv[1], "--wav" in sys.argv[2:])
