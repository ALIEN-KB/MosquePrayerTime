#!/usr/bin/env python3
"""Synthesizes the app's built-in alarm tones (original sounds, no third-party recordings).

Usage: python3 tools/make_tones.py   (needs numpy and ffmpeg with libvorbis)
Writes app/src/main/res/raw/tone_*.ogg. Each tone ends in silence so it loops cleanly.
"""
import os, subprocess, tempfile, wave
import numpy as np

RATE = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app", "src", "main", "res", "raw")


def bell(freq, dur, decay=3.0, partials=((1, 1.0), (2.0, 0.5), (3.0, 0.25), (4.2, 0.12))):
    t = np.arange(int(RATE * dur)) / RATE
    attack = np.minimum(1.0, t / 0.005)
    s = sum(a * np.sin(2 * np.pi * freq * m * t) * np.exp(-decay * m ** 0.5 * t) for m, a in partials)
    return s * attack


def place(track, sound, at):
    i = int(at * RATE)
    track[i:i + len(sound)] += sound[: len(track) - i]


def note(name):
    names = {"C": -9, "D": -7, "E": -5, "F": -4, "G": -2, "A": 0, "B": 2}
    return 440.0 * 2 ** ((names[name[0]] + 12 * (int(name[-1]) - 4)) / 12)


def chime():
    track = np.zeros(RATE * 6)
    for i, n in enumerate(["E5", "G5", "C6", "G5", "E5", "C6"]):
        place(track, bell(note(n), 2.5, decay=2.5), i * 0.55)
    return track


def morning_bells():
    track = np.zeros(RATE * 8)
    for i, n in enumerate(["D4", "A4", "F4", "D5", "A4", "C5", "D5"]):
        place(track, bell(note(n), 3.5, decay=1.6), i * 0.8)
    return track


def gentle_rise():
    dur = 6.0
    t = np.arange(int(RATE * dur)) / RATE
    env = np.clip(t / 4.0, 0, 1) * np.clip((dur - 0.3 - t) / 0.3, 0, 1)
    tone = sum(a * np.sin(2 * np.pi * f * t) for f, a in ((note("A4"), 1.0), (note("E5"), 0.5), (note("A5"), 0.25)))
    pulse = 0.75 + 0.25 * np.sin(2 * np.pi * 1.5 * t)
    return tone * env * pulse


def classic():
    track = np.zeros(RATE * 2)
    beep_t = np.arange(int(RATE * 0.12)) / RATE
    beep = np.sin(2 * np.pi * 1000 * beep_t) * np.minimum(1, np.minimum(beep_t, 0.12 - beep_t) / 0.005)
    for i in range(4):
        place(track, beep, i * 0.2)
    return track


def write(name, samples):
    samples = samples / np.max(np.abs(samples)) * 0.85
    pcm = (samples * 32767).astype(np.int16)
    with tempfile.NamedTemporaryFile(suffix=".wav") as tmp:
        with wave.open(tmp.name, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.tobytes())
        path = os.path.join(OUT, f"tone_{name}.ogg")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", tmp.name, "-c:a", "libvorbis", "-q:a", "4", path], check=True)
        print("wrote", path, os.path.getsize(path), "bytes")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    write("chime", chime())
    write("morning_bells", morning_bells())
    write("gentle_rise", gentle_rise())
    write("classic", classic())
