export type RRStats = {
  meanRR: number
  stdRR: number
}

export type PreprocessOptions = {
  useNotch: boolean
  useHighpass: boolean
  useDenoise: boolean
  normalization: 'none' | 'minmax' | 'zscore' | 'robust'
}

export type AnnotationBeat = {
  sample: number
  symbol: string
}

export function detectRPeaksPanTompkins(signal: number[], fs: number): number[] {
  if (!Array.isArray(signal) || signal.length < 8 || fs <= 0) return []

  const diff: number[] = []
  for (let i = 1; i < signal.length; i++) {
    diff.push(signal[i] - signal[i - 1])
  }

  const squared = diff.map((v) => v * v)
  const windowSize = Math.max(1, Math.round(0.15 * fs))
  const integrated = movingAverage(squared, windowSize)

  const maxIntegrated = integrated.reduce((m, v) => Math.max(m, v), 0)
  const minPeakHeight = maxIntegrated > 0 ? maxIntegrated * 0.3 : 0.1
  const minPeakDistance = Math.max(1, Math.round(0.2 * fs))
  const searchRadius = Math.max(1, Math.round(0.1 * fs))

  const coarsePeaks: number[] = []
  let lastPeak = -minPeakDistance
  for (let i = 1; i < integrated.length - 1; i++) {
    const isLocalMax = integrated[i] >= integrated[i - 1] && integrated[i] > integrated[i + 1]
    if (!isLocalMax || integrated[i] < minPeakHeight) continue
    if (i - lastPeak < minPeakDistance) continue
    coarsePeaks.push(i)
    lastPeak = i
  }

  const refined: number[] = []
  for (const peak of coarsePeaks) {
    const start = Math.max(0, peak - searchRadius)
    const end = Math.min(signal.length - 1, peak + searchRadius)
    let maxIdx = start
    for (let i = start + 1; i <= end; i++) {
      if (signal[i] > signal[maxIdx]) maxIdx = i
    }
    if (refined.length === 0 || maxIdx - refined[refined.length - 1] >= minPeakDistance) {
      refined.push(maxIdx)
    }
  }

  return refined
}

export function calculateRRStats(rPeaks: number[], fs: number): RRStats {
  if (!Array.isArray(rPeaks) || rPeaks.length < 2 || fs <= 0) {
    return { meanRR: 800, stdRR: 100 }
  }

  const rr = []
  for (let i = 1; i < rPeaks.length; i++) {
    rr.push(((rPeaks[i] - rPeaks[i - 1]) / fs) * 1000)
  }
  if (rr.length === 0) return { meanRR: 800, stdRR: 100 }

  const meanRR = rr.reduce((s, v) => s + v, 0) / rr.length
  const variance = rr.reduce((s, v) => s + (v - meanRR) * (v - meanRR), 0) / rr.length
  return { meanRR, stdRR: Math.sqrt(Math.max(variance, 0)) }
}

export function optimizePatchLength(meanRR: number, fs: number, minLen = 32, maxLen = 256, powerOfTwo = true): number {
  const rrSamples = Math.max(1, Math.round((meanRR / 1000) * fs))
  const target = rrSamples * 0.8
  let patchLen = target

  if (powerOfTwo) {
    let p = 1
    while (p < target) p *= 2
    const lower = Math.max(minLen, p / 2)
    patchLen = Math.abs(target - lower) <= Math.abs(target - p) ? lower : p
  }

  patchLen = Math.max(minLen, Math.min(maxLen, Math.round(patchLen)))
  if (patchLen % 2 !== 0) patchLen += 1
  return patchLen
}

export function buildPatchWindows(rPeaks: number[], patchLen: number, signalLen: number): Array<{ start: number; end: number }> {
  const windows: Array<{ start: number; end: number }> = []
  const before = Math.floor(patchLen / 3)
  const after = patchLen - before
  for (const peak of rPeaks) {
    const start = Math.max(0, peak - before)
    const end = Math.min(signalLen, peak + after)
    if (end > start) windows.push({ start, end })
  }
  return windows
}

export function preprocessSignal(signal: number[], fs: number, options: PreprocessOptions): number[] {
  if (!Array.isArray(signal) || signal.length === 0) return []
  let out = [...signal]
  if (options.useNotch) out = notchFilter60Hz(out, fs)
  if (options.useHighpass) out = highpassOnePole(out, fs, 0.5)
  if (options.useDenoise) out = smoothMedian(out, Math.max(3, Math.round(fs * 0.02)))
  return normalizeSignal(out, options.normalization)
}

export function extractPatch(signal: number[], start: number, end: number): number[] {
  const s = Math.max(0, Math.floor(start))
  const e = Math.min(signal.length, Math.ceil(end))
  if (e <= s) return []
  return signal.slice(s, e)
}

export function mapBeatColor(symbol: string): string {
  const key = (symbol || '?').trim()
  const map: Record<string, string> = {
    N: '#22c55e',
    L: '#22c55e',
    R: '#22c55e',
    e: '#22c55e',
    j: '#22c55e',
    V: '#ef4444',
    E: '#ef4444',
    S: '#f59e0b',
    A: '#f59e0b',
    a: '#f59e0b',
    J: '#f59e0b',
    F: '#a855f7',
    Q: '#94a3b8',
    '?': '#94a3b8',
    '/': '#94a3b8',
    f: '#94a3b8'
  }
  return map[key] || '#94a3b8'
}

export function attachBeatLabelsToRPeaks(rPeaks: number[], annotations: AnnotationBeat[], fs: number): string[] {
  if (!rPeaks.length) return []
  const window = Math.max(1, Math.round(0.12 * fs))
  return rPeaks.map((r) => {
    let best: AnnotationBeat | null = null
    let bestDist = Number.POSITIVE_INFINITY
    for (const ann of annotations) {
      const d = Math.abs(ann.sample - r)
      if (d <= window && d < bestDist) {
        best = ann
        bestDist = d
      }
    }
    return best?.symbol || '?'
  })
}

function movingAverage(values: number[], windowSize: number): number[] {
  if (values.length === 0) return []
  const out = new Array(values.length).fill(0)
  let sum = 0
  for (let i = 0; i < values.length; i++) {
    sum += values[i]
    if (i >= windowSize) sum -= values[i - windowSize]
    const denom = i + 1 < windowSize ? i + 1 : windowSize
    out[i] = sum / denom
  }
  return out
}

function notchFilter60Hz(signal: number[], fs: number): number[] {
  if (fs <= 0) return signal
  const f0 = 60
  const q = 30
  const w0 = (2 * Math.PI * f0) / fs
  const alpha = Math.sin(w0) / (2 * q)
  const b0 = 1
  const b1 = -2 * Math.cos(w0)
  const b2 = 1
  const a0 = 1 + alpha
  const a1 = -2 * Math.cos(w0)
  const a2 = 1 - alpha

  const out = new Array(signal.length).fill(0)
  for (let n = 0; n < signal.length; n++) {
    const x0 = signal[n]
    const x1 = n > 0 ? signal[n - 1] : 0
    const x2 = n > 1 ? signal[n - 2] : 0
    const y1 = n > 0 ? out[n - 1] : 0
    const y2 = n > 1 ? out[n - 2] : 0
    out[n] = (b0 / a0) * x0 + (b1 / a0) * x1 + (b2 / a0) * x2 - (a1 / a0) * y1 - (a2 / a0) * y2
  }
  return out
}

function highpassOnePole(signal: number[], fs: number, cutoffHz: number): number[] {
  if (signal.length === 0 || fs <= 0) return signal
  const rc = 1 / (2 * Math.PI * Math.max(0.01, cutoffHz))
  const dt = 1 / fs
  const alpha = rc / (rc + dt)
  const out = new Array(signal.length).fill(0)
  out[0] = signal[0]
  for (let i = 1; i < signal.length; i++) {
    out[i] = alpha * (out[i - 1] + signal[i] - signal[i - 1])
  }
  return out
}

function smoothMedian(signal: number[], window: number): number[] {
  const w = Math.max(3, window % 2 === 0 ? window + 1 : window)
  const half = Math.floor(w / 2)
  const out = new Array(signal.length).fill(0)
  for (let i = 0; i < signal.length; i++) {
    const start = Math.max(0, i - half)
    const end = Math.min(signal.length, i + half + 1)
    const arr = signal.slice(start, end).sort((a, b) => a - b)
    out[i] = arr[Math.floor(arr.length / 2)]
  }
  return out
}

function normalizeSignal(signal: number[], mode: PreprocessOptions['normalization']): number[] {
  if (signal.length === 0 || mode === 'none') return signal
  if (mode === 'minmax') {
    let min = signal[0]
    let max = signal[0]
    for (let i = 1; i < signal.length; i++) {
      if (signal[i] < min) min = signal[i]
      if (signal[i] > max) max = signal[i]
    }
    const d = max - min
    if (d <= 1e-12) return signal.map(() => 0)
    return signal.map((v) => (v - min) / d)
  }
  if (mode === 'zscore') {
    let sum = 0
    for (let i = 0; i < signal.length; i++) sum += signal[i]
    const mean = sum / signal.length
    let variance = 0
    for (let i = 0; i < signal.length; i++) variance += (signal[i] - mean) * (signal[i] - mean)
    variance /= signal.length
    const std = Math.sqrt(Math.max(variance, 1e-12))
    return signal.map((v) => (v - mean) / std)
  }
  const sorted = [...signal].sort((a, b) => a - b)
  const q1 = percentile(sorted, 25)
  const q2 = percentile(sorted, 50)
  const q3 = percentile(sorted, 75)
  const iqr = Math.max(q3 - q1, 1e-12)
  return signal.map((v) => (v - q2) / iqr)
}

function percentile(sorted: number[], p: number): number {
  if (sorted.length === 0) return 0
  const idx = (p / 100) * (sorted.length - 1)
  const lo = Math.floor(idx)
  const hi = Math.ceil(idx)
  if (lo === hi) return sorted[lo]
  const t = idx - lo
  return sorted[lo] * (1 - t) + sorted[hi] * t
}
