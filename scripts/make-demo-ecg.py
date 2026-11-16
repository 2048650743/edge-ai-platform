# -*- coding: utf-8 -*-
"""从 Android assets 的 MIT-BIH SVDB 记录裁剪演示用 10 秒心电文件。

数据源：MyApplication/app/src/main/assets/ecg_data/*.dat
  MIT-BIH Supraventricular Arrhythmia Database（PhysioNet svdb 1.0.0）
  format 212，128Hz，2 通道，gain=200 —— 与 web-app 解析器/Android 端默认参数一致。

经实测（2026-11-16，mortis-main 模型）各记录 10s 窗口的分类结果：
  879  -> V  Ventricular Ectopic  0.999  HIGH   （主演示：MIT-BIH 恶性室性异位搏动库的室速片段）
  808  -> N  Normal                   0.999  LOW    （对比：正常窦律）
  800  -> Q  Unknown                  0.000  MEDIUM （低置信度 → 人工复核挂起）

用法：python scripts/make-demo-ecg.py
输出：docs/demo-assets/{demo-vt,demo-normal,demo-review}.dat/.hea
"""
import os
import struct

FS = 128
GAIN = 200
DURATION_SEC = 10

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC_DIR = os.path.join(ROOT, "MyApplication", "app", "src", "main", "assets", "ecg_data")
OUT_DIR = os.path.join(ROOT, "docs", "demo-assets")

# (输出名, 源记录, 起点秒, 说明)
PLAN = [
    ("demo-vt", "879", 0, "Ventricular Ectopic (VT run segment), HIGH"),
    ("demo-normal", "808", 60, "Normal Sinus Rhythm, LOW"),
    ("demo-review", "800", 0, "low-confidence sample for human review"),
]


def decode212_bytes(data: bytes):
    out = []
    for i in range(0, len(data) - 2, 3):
        b0, b1, b2 = data[i], data[i + 1], data[i + 2]
        s1 = ((b1 & 0x0F) << 8) | b0
        s2 = ((b1 & 0xF0) << 4) | b2
        if s1 > 2047:
            s1 -= 4096
        if s2 > 2047:
            s2 -= 4096
        out.append((s1 / GAIN, s2 / GAIN))
    return out


def encode212(samples):
    buf = bytearray()
    for v1, v2 in samples:
        s1 = int(round(v1 * GAIN))
        s2 = int(round(v2 * GAIN))
        s1 = max(-2048, min(2047, s1))
        s2 = max(-2048, min(2047, s2))
        if s1 < 0:
            s1 += 4096
        if s2 < 0:
            s2 += 4096
        buf += bytes([s1 & 0xFF, ((s1 >> 8) & 0x0F) | (((s2 >> 8) & 0x0F) << 4), s2 & 0xFF])
    return bytes(buf)


def write_hea(path, record, n_samples):
    lines = [
        "%s 2 %d" % (record, FS),
        "%s.dat 212 %d 10 0 -15 %d 0 2 MLII" % (record, GAIN, n_samples),
        "%s.dat 212 %d 10 0 -15 %d 0 2 V5" % (record, GAIN, n_samples),
        "# trimmed from MIT-BIH SVDB record (PhysioNet svdb 1.0.0) for demo",
    ]
    with open(path, "w", encoding="ascii") as f:
        f.write("\n".join(lines) + "\n")


def main():
    if not os.path.isdir(SRC_DIR):
        raise SystemExit("未找到 MIT-BIH 源数据目录：%s" % SRC_DIR)
    os.makedirs(OUT_DIR, exist_ok=True)
    n_win = FS * DURATION_SEC
    for name, rec, start_sec, desc in PLAN:
        src = os.path.join(SRC_DIR, rec + ".dat")
        if not os.path.isfile(src):
            raise SystemExit("缺少源记录：%s" % src)
        sig = decode212_bytes(open(src, "rb").read())
        start = start_sec * FS
        window = sig[start:start + n_win]
        if len(window) < n_win:
            raise SystemExit("记录 %s 长度不足" % rec)
        dat = os.path.join(OUT_DIR, name + ".dat")
        hea = os.path.join(OUT_DIR, name + ".hea")
        with open(dat, "wb") as f:
            f.write(encode212(window))
        write_hea(hea, name, len(window))
        print("生成 %s（源记录 %s @%ds，%d 采样点 x 2 通道，%ds @%dHz）- %s" % (
            dat, rec, start_sec, len(window), DURATION_SEC, FS, desc))


if __name__ == "__main__":
    main()
