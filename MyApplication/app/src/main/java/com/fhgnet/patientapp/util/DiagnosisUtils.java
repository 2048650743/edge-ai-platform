package com.fhgnet.patientapp.util;

import java.util.HashMap;
import java.util.Map;

/**
 * 诊断标签工具
 */
public class DiagnosisUtils {

    private static final Map<String, String> LABEL_MAP = new HashMap<>();
    private static final Map<String, String> CLASS_LABEL_MAP = new HashMap<>();

    static {
        // 模型支持的 5 种诊断类型 (N/S/V/F/Q)
        LABEL_MAP.put("Normal", "正常");
        LABEL_MAP.put("Supraventricular Tachycardia", "室上性心动过速");
        LABEL_MAP.put("Ventricular Tachycardia", "室性心动过速");
        LABEL_MAP.put("Fusion Beat", "融合搏动");
        LABEL_MAP.put("Unknown", "未知");

        CLASS_LABEL_MAP.put("N", "正常");
        CLASS_LABEL_MAP.put("S", "室上性心动过速");
        CLASS_LABEL_MAP.put("V", "室性心动过速");
        CLASS_LABEL_MAP.put("F", "融合搏动");
        CLASS_LABEL_MAP.put("Q", "未知");
    }

    public static String getDiagnosisLabel(String predictedLabel, String predictedClass) {
        if (predictedLabel != null && !predictedLabel.trim().isEmpty()) {
            String chinese = LABEL_MAP.get(predictedLabel);
            if (chinese != null) return chinese;
            return predictedLabel;
        }
        if (predictedClass != null && !predictedClass.trim().isEmpty()) {
            String chinese = CLASS_LABEL_MAP.get(predictedClass.toUpperCase());
            if (chinese != null) return chinese;
            return predictedClass;
        }
        return "未分类";
    }

    public static String getDiagnosisLabelByClass(String predictedClass) {
        if (predictedClass == null || predictedClass.trim().isEmpty()) {
            return "未分类";
        }
        String chinese = CLASS_LABEL_MAP.get(predictedClass.toUpperCase());
        return chinese != null ? chinese : predictedClass;
    }

    /** 风险等级中文 */
    public static String getRiskLabel(String riskLevel) {
        if (riskLevel == null) return "未知";
        switch (riskLevel.toUpperCase()) {
            case "HIGH": return "高风险";
            case "MEDIUM": return "中风险";
            case "LOW": return "低风险";
            default: return "未知";
        }
    }
}
