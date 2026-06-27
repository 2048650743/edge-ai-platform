export type ParsedRecord = {
  recordName: string
  samplingRate: number
  leadNames: string[]
  signal: number[][]
  annotations: Array<{
    sample: number
    symbol: string
  }>
}

export type ParseWindowOptions = {
  startSec?: number
  durationSec?: number
}

type HeaderInfo = {
  recordName: string
  nsig: number
  fs: number
  signalSpecs: Array<{
    fileName: string
    format: number
    gain: number
    baseline: number
    leadName: string
  }>
}

export async function parseMitbihRecordGroup(files: File[], options: ParseWindowOptions = {}): Promise<ParsedRecord> {
  if (!files || files.length === 0) {
    throw new Error('请上传 .dat 文件')
  }

  // 查找 .dat 文件（必需）
  const dat = files.find((f) => f.name.toLowerCase().endsWith('.dat'))
  if (!dat) throw new Error('缺少 .dat 数据文件，请上传 ECG 信号文件')

  // 只支持 .dat 文件
  // MIT-BIH SVDB dataset: 128Hz, format 212, 2 channels
  // Reference: https://physionet.org/content/svdb/1.0.0/
  const hea = files.find((f) => f.name.toLowerCase().endsWith('.hea'))
  let fs = 128 // MIT-BIH SVDB default sampling rate
  let format = 212 // MIT-BIH SVDB uses format 212
  let nsig = 2
  let gain = 200 // SVDB default gain is 200 (from .hea: 212 200 10 0 -15)
  let baseline = 0
  let leadNames = ['ECG1', 'ECG2']

  if (hea) {
    const text = await hea.text()
    const lines = text.split('\n').filter(l => l.trim().length > 0)
    if (lines.length > 0) {
      const parts = lines[0].trim().split(/\s+/)
      if (parts.length >= 3) {
        nsig = parseInt(parts[1], 10) || 2
        fs = parseFloat(parts[2]) || 128
      }
      if (lines.length > 1) {
        const p1 = lines[1].trim().split(/\s+/)
        if (p1.length >= 3) {
          format = parseInt(p1[1], 10) || 16
          const gainStr = p1[2].split('/')[0]
          gain = parseFloat(gainStr) || 1000
          baseline = p1.length >= 5 ? parseInt(p1[4], 10) : 0
          if (p1.length >= 9) leadNames[0] = p1[8]
        }
      }
      if (lines.length > 2 && nsig > 1) {
        const p2 = lines[2].trim().split(/\s+/)
        if (p2.length >= 9) leadNames[1] = p2[8]
      }
    }
  }

  const header: HeaderInfo = {
    recordName: dat.name.replace(/\.[^.]+$/, '') || 'ECG-Record',
    nsig,
    fs,
    signalSpecs: [
      { fileName: dat.name, format, gain, baseline, leadName: leadNames[0] },
      { fileName: dat.name, format, gain, baseline, leadName: leadNames[1] }
    ]
  }

  const signal = format === 212 ? await decode212(dat, header, options) : await decode16(dat, header, options)
  if (signal.length < 64) throw new Error('记录文件有效采样点不足（<64）')
  
  const annotations: Array<{ sample: number; symbol: string }> = []

  const finalLeadNames = header.signalSpecs.map((s) => s.leadName || 'ECG').slice(0, 2)
  if (finalLeadNames.length === 1) finalLeadNames.push(finalLeadNames[0])

  return {
    recordName: header.recordName,
    samplingRate: header.fs > 0 ? header.fs : 250,
    leadNames: finalLeadNames,
    signal,
    annotations
  }
}

async function decode212(file: File, header: HeaderInfo, options: ParseWindowOptions): Promise<number[][]> {
  const buffer = await file.arrayBuffer()
  const bytes = new Uint8Array(buffer)
  const out: number[][] = []

  const ch1 = header.signalSpecs[0]
  const ch2 = header.signalSpecs[1] || header.signalSpecs[0]
  const fs = header.fs > 0 ? header.fs : 250

  const startSec = Number.isFinite(options.startSec) ? Math.max(0, Number(options.startSec)) : 0
  const durationSec = Number.isFinite(options.durationSec) ? Math.max(0, Number(options.durationSec)) : 0
  const startSample = Math.floor(startSec * fs)
  const endSample = durationSec > 0 ? startSample + Math.floor(durationSec * fs) : Number.POSITIVE_INFINITY

  let sampleIndex = 0
  for (let i = 0; i + 2 < bytes.length; i += 3) {
    const b0 = bytes[i]
    const b1 = bytes[i + 1]
    const b2 = bytes[i + 2]

    let s1 = ((b1 & 0x0f) << 8) | b0
    let s2 = ((b1 & 0xf0) << 4) | b2
    if (s1 > 2047) s1 -= 4096
    if (s2 > 2047) s2 -= 4096

    if (sampleIndex >= startSample && sampleIndex < endSample) {
      const v1 = (s1 - ch1.baseline) / ch1.gain
      const v2 = (s2 - ch2.baseline) / ch2.gain
      out.push([v1, v2])
    }

    sampleIndex += 1
    if (sampleIndex >= endSample) break
  }

  return out
}

async function decode16(file: File, header: HeaderInfo, options: ParseWindowOptions): Promise<number[][]> {
  const buffer = await file.arrayBuffer()
  const dataView = new DataView(buffer)
  const out: number[][] = []

  const ch1 = header.signalSpecs[0]
  const ch2 = header.signalSpecs[1] || header.signalSpecs[0]
  const fs = header.fs > 0 ? header.fs : 128

  const startSec = Number.isFinite(options.startSec) ? Math.max(0, Number(options.startSec)) : 0
  const durationSec = Number.isFinite(options.durationSec) ? Math.max(0, Number(options.durationSec)) : 0
  const startSample = Math.floor(startSec * fs)
  const endSample = durationSec > 0 ? startSample + Math.floor(durationSec * fs) : Number.POSITIVE_INFINITY

  let sampleIndex = 0
  // format 16 is 16-bit little-endian signed integer
  const nsig = header.nsig || 2
  const bytesPerSample = 2
  const bytesPerFrame = nsig * bytesPerSample

  for (let i = 0; i + bytesPerFrame <= buffer.byteLength; i += bytesPerFrame) {
    if (sampleIndex >= startSample && sampleIndex < endSample) {
      let s1 = dataView.getInt16(i, true)
      let s2 = nsig > 1 ? dataView.getInt16(i + 2, true) : s1

      const v1 = (s1 - ch1.baseline) / ch1.gain
      const v2 = (s2 - ch2.baseline) / ch2.gain
      out.push([v1, v2])
    }

    sampleIndex += 1
    if (sampleIndex >= endSample) break
  }

  return out
}
