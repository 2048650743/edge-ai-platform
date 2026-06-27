export const getDiagnosisLabel = (predictedLabel?: string, predictedClass?: string): string => {
  // 仅支持模型输出的 5 种诊断类型 (N/S/V/F/Q)
  const labelMap: Record<string, string> = {
    'Normal': '正常',
    'Supraventricular Tachycardia': '室上性心动过速',
    'Ventricular Tachycardia': '室性心动过速',
    'Fusion Beat': '融合搏动',
    'Unknown': '未知',
  }

  const classLabelMap: Record<string, string> = {
    'N': '正常',
    'S': '室上性心动过速',
    'V': '室性心动过速',
    'F': '融合搏动',
    'Q': '未知',
  }

  if (predictedLabel && predictedLabel.trim()) {
    const trimmed = predictedLabel.trim()
    // Exact match first
    if (labelMap[trimmed]) {
      return labelMap[trimmed]
    }
    // Case-insensitive / partial match
    const lowerTrimmed = trimmed.toLowerCase()
    for (const [en, cn] of Object.entries(labelMap)) {
      if (lowerTrimmed === en.toLowerCase() || lowerTrimmed.includes(en.toLowerCase())) {
        return cn
      }
    }
    return trimmed
  }

  if (predictedClass && predictedClass.trim()) {
    const chinese = classLabelMap[predictedClass.toUpperCase()]
    if (chinese) {
      return chinese
    }
    return predictedClass
  }

  return '未分类'
}

export const getFollowupLabel = (type?: string): string => {
  if (!type) return 'N/A'
  const map: Record<string, string> = {
    'RECHECK': '复查',
    'MONITORING': '监测',
    'EMERGENCY': '紧急处理',
    'CONSULTATION': '会诊',
    'LIFESTYLE': '生活方式调整',
    'NONE': '无需随访',
  }
  return map[type.toUpperCase()] || type
}

export const getDiagnosisLabelByClass = (predictedClass?: string): string => {
  const classLabelMap: Record<string, string> = {
    'N': '正常',
    'S': '室上性心动过速',
    'V': '室性心动过速',
    'F': '融合搏动',
    'Q': '未知',
  }

  if (!predictedClass || !predictedClass.trim()) {
    return '未分类'
  }

  const chinese = classLabelMap[predictedClass.toUpperCase()]
  if (chinese) {
    return chinese
  }
  return predictedClass
}
