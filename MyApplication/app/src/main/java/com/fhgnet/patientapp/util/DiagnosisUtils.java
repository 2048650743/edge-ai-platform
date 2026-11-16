package com.fhgnet.patientapp.util;

import java.util.HashMap;
import java.util.Map;

/**
 * 诊断标签工具
 *
 * <p>心搏级五分类（AAMI / MIT-BIH：N / S / V / F / Q）。
 * S/V 表示异位搏动（早搏），不是"室上性心动过速 / 室性心动过速"这类心律失常诊断结论；
 * 历史数据曾落库为 Tachycardia，故英文标签对新旧两套命名都做兼容。</p>
 */
public class DiagnosisUtils {

    private static final Map<String, String> CLASS_LABEL_MAP = new HashMap<>();
    private static final Map<String, String> EN_TO_CLASS = new HashMap<>();

    static {
        CLASS_LABEL_MAP.put("N", "正常");
        CLASS_LABEL_MAP.put("S", "室上性早搏");
        CLASS_LABEL_MAP.put("V", "室性早搏");
        CLASS_LABEL_MAP.put("F", "融合搏动");
        CLASS_LABEL_MAP.put("Q", "无法判定");

        EN_TO_CLASS.put("normal", "N");
        EN_TO_CLASS.put("normal sinus rhythm", "N");
        EN_TO_CLASS.put("nsr", "N");
        EN_TO_CLASS.put("supraventricular ectopic", "S");
        EN_TO_CLASS.put("supraventricular ectopic beat", "S");
        EN_TO_CLASS.put("supraventricular tachycardia", "S"); // 历史数据的旧叫法
        EN_TO_CLASS.put("sveb", "S");
        EN_TO_CLASS.put("ventricular ectopic", "V");
        EN_TO_CLASS.put("ventricular ectopic beat", "V");
        EN_TO_CLASS.put("ventricular tachycardia", "V"); // 历史数据的旧叫法
        EN_TO_CLASS.put("veb", "V");
        EN_TO_CLASS.put("fusion beat", "F");
        EN_TO_CLASS.put("fusion", "F");
        EN_TO_CLASS.put("unclassified", "Q");
        EN_TO_CLASS.put("unclassifiable", "Q");
        EN_TO_CLASS.put("unknown", "Q");
    }

    private static String normalize(String raw) {
        return raw.toLowerCase().replaceAll("[_-]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** 英文标签或类别码 → 中文名；无法识别返回 null */
    private static String resolve(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String trimmed = raw.trim();
        String key = normalize(trimmed);

        String direct = EN_TO_CLASS.get(key);
        if (direct != null) return CLASS_LABEL_MAP.get(direct);

        String byClass = CLASS_LABEL_MAP.get(trimmed.toUpperCase());
        if (byClass != null) return byClass;

        // 子串兜底：最长命中优先
        String bestKey = null;
        for (String candidate : EN_TO_CLASS.keySet()) {
            if (key.contains(candidate) && (bestKey == null || candidate.length() > bestKey.length())) {
                bestKey = candidate;
            }
        }
        return bestKey != null ? CLASS_LABEL_MAP.get(EN_TO_CLASS.get(bestKey)) : null;
    }

    private static String passthroughIfChinese(String raw) {
        for (char c : raw.toCharArray()) {
            if (c >= 0x4E00 && c <= 0x9FA5) return raw;
        }
        return null;
    }

    public static String getDiagnosisLabel(String predictedLabel, String predictedClass) {
        if (predictedLabel != null && !predictedLabel.trim().isEmpty()) {
            String chinese = resolve(predictedLabel);
            if (chinese != null) return chinese;
            String passthrough = passthroughIfChinese(predictedLabel.trim());
            if (passthrough != null) return passthrough;
            if (predictedClass != null && !predictedClass.trim().isEmpty()) {
                String byClass = CLASS_LABEL_MAP.get(predictedClass.trim().toUpperCase());
                if (byClass != null) return byClass;
            }
            return predictedLabel.trim();
        }
        return getDiagnosisLabelByClass(predictedClass);
    }

    public static String getDiagnosisLabelByClass(String predictedClass) {
        if (predictedClass == null || predictedClass.trim().isEmpty()) {
            return "未分类";
        }
        String chinese = CLASS_LABEL_MAP.get(predictedClass.trim().toUpperCase());
        return chinese != null ? chinese : predictedClass.trim();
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
