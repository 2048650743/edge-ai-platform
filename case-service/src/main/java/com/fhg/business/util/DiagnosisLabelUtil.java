package com.fhg.business.util;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 心搏级五分类（AAMI / MIT-BIH：N / S / V / F / Q）的中文显示名。
 *
 * <p>术语说明：S/V 表示<b>异位搏动（早搏）</b>，不是"室上性心动过速 / 室性心动过速"这类心律失常诊断结论。
 * 历史数据里曾把 S/V 落库为 Tachycardia，因此英文标签对新旧两套命名都做兼容。</p>
 */
public class DiagnosisLabelUtil {

    /** 类别码 → 中文名 */
    private static final Map<String, String> CLASS_LABEL_MAP = new LinkedHashMap<>();

    /** 英文标签（小写归一）→ 类别码 */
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

    /** 中文名也接受作为输入（历史数据直接落库中文） */
    private static String passthroughIfChinese(String raw) {
        for (char c : raw.toCharArray()) {
            if (c >= 0x4E00 && c <= 0x9FA5) {
                return raw;
            }
        }
        return null;
    }

    private static String normalize(String raw) {
        return raw.toLowerCase(Locale.ROOT).replaceAll("[_-]+", " ").replaceAll("\\s+", " ").trim();
    }

    /** 英文标签或类别码 → 中文名；无法识别返回 null */
    private static String resolve(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        String key = normalize(trimmed);

        String direct = EN_TO_CLASS.get(key);
        if (direct != null) {
            return CLASS_LABEL_MAP.get(direct);
        }

        String byClass = CLASS_LABEL_MAP.get(trimmed.toUpperCase(Locale.ROOT));
        if (byClass != null) {
            return byClass;
        }

        // 子串兜底：最长命中优先，避免短键抢先匹配
        String bestKey = null;
        for (String candidate : EN_TO_CLASS.keySet()) {
            if (key.contains(candidate) && (bestKey == null || candidate.length() > bestKey.length())) {
                bestKey = candidate;
            }
        }
        return bestKey != null ? CLASS_LABEL_MAP.get(EN_TO_CLASS.get(bestKey)) : null;
    }

    public static String getChineseLabel(String predictedLabel, String predictedClass) {
        if (predictedLabel != null && !predictedLabel.isBlank()) {
            String chinese = resolve(predictedLabel);
            if (chinese != null) {
                return chinese;
            }
            String passthrough = passthroughIfChinese(predictedLabel.trim());
            if (passthrough != null) {
                return passthrough;
            }
            if (predictedClass != null && !predictedClass.isBlank()) {
                String byClass = CLASS_LABEL_MAP.get(predictedClass.trim().toUpperCase(Locale.ROOT));
                if (byClass != null) {
                    return byClass;
                }
            }
            return predictedLabel.trim();
        }
        return getChineseLabelByClass(predictedClass);
    }

    public static String getChineseLabel(String predictedLabel) {
        if (predictedLabel == null || predictedLabel.isBlank()) {
            return "未分类";
        }
        String chinese = resolve(predictedLabel);
        if (chinese != null) {
            return chinese;
        }
        String passthrough = passthroughIfChinese(predictedLabel.trim());
        return passthrough != null ? passthrough : predictedLabel.trim();
    }

    public static String getChineseLabelByClass(String predictedClass) {
        if (predictedClass == null || predictedClass.isBlank()) {
            return "未分类";
        }
        String chinese = CLASS_LABEL_MAP.get(predictedClass.trim().toUpperCase(Locale.ROOT));
        return chinese != null ? chinese : predictedClass.trim();
    }
}
