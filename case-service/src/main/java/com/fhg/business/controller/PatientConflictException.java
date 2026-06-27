package com.fhg.business.controller;

import java.util.List;
import java.util.Map;

/**
 * 患者重名冲突异常 — 当 resolvePatient 返回多个候选人时抛出
 */
public class PatientConflictException extends RuntimeException {
    private final String inputName;
    private final List<Map<String, String>> candidates;

    public PatientConflictException(String inputName, List<Map<String, String>> candidates) {
        super("找到多个名为「" + inputName + "」的患者，请选择");
        this.inputName = inputName;
        this.candidates = candidates;
    }

    public String getInputName() { return inputName; }
    public List<Map<String, String>> getCandidates() { return candidates; }
}
