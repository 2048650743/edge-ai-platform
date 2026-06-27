package com.fhg.business.util;

import java.util.HashMap;
import java.util.Map;

public class DiagnosisLabelUtil {
    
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
    
    public static String getChineseLabel(String predictedLabel, String predictedClass) {
        if (predictedLabel != null && !predictedLabel.isBlank()) {
            String chinese = LABEL_MAP.get(predictedLabel);
            if (chinese != null) {
                return chinese;
            }
            return predictedLabel;
        }
        
        if (predictedClass != null && !predictedClass.isBlank()) {
            String chinese = CLASS_LABEL_MAP.get(predictedClass.toUpperCase());
            if (chinese != null) {
                return chinese;
            }
            return predictedClass;
        }
        
        return "未分类";
    }
    
    public static String getChineseLabel(String predictedLabel) {
        if (predictedLabel == null || predictedLabel.isBlank()) {
            return "未分类";
        }
        String chinese = LABEL_MAP.get(predictedLabel);
        if (chinese != null) {
            return chinese;
        }
        return predictedLabel;
    }
    
    public static String getChineseLabelByClass(String predictedClass) {
        if (predictedClass == null || predictedClass.isBlank()) {
            return "未分类";
        }
        String chinese = CLASS_LABEL_MAP.get(predictedClass.toUpperCase());
        if (chinese != null) {
            return chinese;
        }
        return predictedClass;
    }
}
