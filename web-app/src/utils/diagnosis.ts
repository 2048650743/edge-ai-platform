/**
 * 诊断分类的中文显示名（AAMI / MIT-BIH 五分类：N / S / V / F / Q）。
 *
 * 术语说明（答辩口径）：本系统做的是**心搏级**分类，S/V 指的是异位搏动（早搏），
 * 不等于"室上性心动过速 / 室性心动过速"这类心律失常诊断结论。
 * 历史数据里曾把 S/V 写成 Tachycardia，映射表对新旧两套英文名都做兼容。
 */
const CLASS_CN: Record<string, string> = {
  N: '正常',
  S: '室上性早搏',
  V: '室性早搏',
  F: '融合搏动',
  Q: '无法判定',
}

/** 英文标签（小写、空格归一）→ 类别码。兼容历史命名。 */
const EN_TO_CLASS: Record<string, string> = {
  normal: 'N',
  'normal sinus rhythm': 'N',
  nsr: 'N',
  'supraventricular ectopic': 'S',
  'supraventricular ectopic beat': 'S',
  'supraventricular tachycardia': 'S', // 历史数据的旧叫法
  sveb: 'S',
  'ventricular ectopic': 'V',
  'ventricular ectopic beat': 'V',
  'ventricular tachycardia': 'V', // 历史数据的旧叫法
  veb: 'V',
  'fusion beat': 'F',
  fusion: 'F',
  unclassified: 'Q',
  unclassifiable: 'Q',
  unknown: 'Q',
}

function normalizeKey(raw: string): string {
  return raw.toLowerCase().replace(/[_-]+/g, ' ').replace(/\s+/g, ' ').trim()
}

function resolveToChinese(raw: string): string | undefined {
  const key = normalizeKey(raw)
  if (EN_TO_CLASS[key]) return CLASS_CN[EN_TO_CLASS[key]]

  const upper = raw.trim().toUpperCase()
  if (CLASS_CN[upper]) return CLASS_CN[upper]

  // 子串兜底：最长命中优先，避免短键抢先匹配
  let best = ''
  for (const k of Object.keys(EN_TO_CLASS)) {
    if (key.includes(k) && k.length > best.length) best = k
  }
  return best ? CLASS_CN[EN_TO_CLASS[best]] : undefined
}

export const getDiagnosisLabel = (predictedLabel?: string, predictedClass?: string): string => {
  const label = (predictedLabel || '').trim()

  if (label) {
    const resolved = resolveToChinese(label)
    if (resolved) return resolved
    // 已经是中文（历史数据直接落库中文），原样显示
    if (/[\u4e00-\u9fa5]/.test(label)) return label
    // 英文但未收录：用类别码兜底，再不行原样显示，便于发现问题
    const byClass = predictedClass ? CLASS_CN[predictedClass.trim().toUpperCase()] : undefined
    return byClass || label
  }

  if (predictedClass && predictedClass.trim()) {
    const cls = predictedClass.trim().toUpperCase()
    return CLASS_CN[cls] || predictedClass.trim()
  }

  return '未分类'
}

export const getDiagnosisLabelByClass = (predictedClass?: string): string => {
  if (!predictedClass || !predictedClass.trim()) return '未分类'
  const cls = predictedClass.trim().toUpperCase()
  return CLASS_CN[cls] || predictedClass.trim()
}

export const getFollowupLabel = (type?: string): string => {
  if (!type) return 'N/A'
  const map: Record<string, string> = {
    RECHECK: '复查',
    MONITORING: '监测',
    EMERGENCY: '紧急处理',
    CONSULTATION: '会诊',
    LIFESTYLE: '生活方式调整',
    NONE: '无需随访',
  }
  return map[type.toUpperCase()] || type
}

/** 供筛选下拉等场景复用，保证文案与展示一致 */
export const DIAGNOSIS_CLASS_OPTIONS = [
  { value: 'N', label: `${CLASS_CN.N} (N)` },
  { value: 'S', label: `${CLASS_CN.S} (S)` },
  { value: 'V', label: `${CLASS_CN.V} (V)` },
  { value: 'F', label: `${CLASS_CN.F} (F)` },
  { value: 'Q', label: `${CLASS_CN.Q} (Q)` },
]
