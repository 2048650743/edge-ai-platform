package com.fhgnet.patientapp.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * MIT-BIH 记录解析器（模拟）
 * 复刻 mobile-app/src/utils/mitbihRecordParser.ts
 */
public class MitbihRecordParser {

    public static class ParsedRecord {
        public String recordName;
        public int samplingRate;
        public String[] leadNames;
        public List<List<Double>> signal;
        public List<Annotation> annotations;

        public ParsedRecord() {
            signal = new ArrayList<>();
            annotations = new ArrayList<>();
        }
    }

    public static class Annotation {
        public int sample;
        public String symbol;
    }

    private static class SampleRecord {
        String name;
        String cls;
        String label;

        SampleRecord(String name, String cls, String label) {
            this.name = name;
            this.cls = cls;
            this.label = label;
        }
    }

    private static final List<SampleRecord> SAMPLE_ECG_RECORDS = Arrays.asList(
            new SampleRecord("100", "N", "正常"),
            new SampleRecord("101", "N", "正常"),
            new SampleRecord("102", "N", "正常"),
            new SampleRecord("103", "N", "正常"),
            new SampleRecord("104", "N", "正常"),
            new SampleRecord("105", "S", "室上性"),
            new SampleRecord("106", "S", "室上性"),
            new SampleRecord("107", "V", "室性"),
            new SampleRecord("108", "V", "室性"),
            new SampleRecord("109", "V", "室性"),
            new SampleRecord("111", "N", "正常"),
            new SampleRecord("112", "N", "正常"),
            new SampleRecord("113", "N", "正常"),
            new SampleRecord("114", "N", "正常"),
            new SampleRecord("115", "N", "正常"),
            new SampleRecord("116", "N", "正常"),
            new SampleRecord("117", "N", "正常"),
            new SampleRecord("118", "V", "室性"),
            new SampleRecord("119", "V", "室性"),
            new SampleRecord("121", "N", "正常"),
            new SampleRecord("122", "N", "正常"),
            new SampleRecord("123", "N", "正常"),
            new SampleRecord("124", "N", "正常"),
            new SampleRecord("200", "V", "室性"),
            new SampleRecord("201", "V", "室性"),
            new SampleRecord("202", "S", "室上性"),
            new SampleRecord("203", "V", "室性"),
            new SampleRecord("205", "S", "室上性"),
            new SampleRecord("207", "V", "室性"),
            new SampleRecord("208", "V", "室性"),
            new SampleRecord("209", "N", "正常"),
            new SampleRecord("210", "V", "室性"),
            new SampleRecord("212", "N", "正常"),
            new SampleRecord("213", "V", "室性"),
            new SampleRecord("214", "V", "室性"),
            new SampleRecord("215", "S", "室上性"),
            new SampleRecord("217", "V", "室性"),
            new SampleRecord("219", "N", "正常"),
            new SampleRecord("220", "V", "室性"),
            new SampleRecord("221", "V", "室性"),
            new SampleRecord("222", "N", "正常"),
            new SampleRecord("223", "N", "正常"),
            new SampleRecord("228", "V", "室性"),
            new SampleRecord("230", "N", "正常"),
            new SampleRecord("231", "N", "正常"),
            new SampleRecord("232", "N", "正常"),
            new SampleRecord("233", "V", "室性"),
            new SampleRecord("234", "N", "正常")
    );

    private static final Random RANDOM = new Random();

    /** 生成 212 格式的 ECG 信号（模拟） */
    private static List<List<Double>> generateECGSignal212(int samplingRate, int durationSec) {
        int numSamples = samplingRate * durationSec;
        List<List<Double>> signal = new ArrayList<>(numSamples);
        double baseFreq = 1 + RANDOM.nextDouble() * 0.5;

        for (int i = 0; i < numSamples; i++) {
            double t = (double) i / samplingRate;

            double s1 = 0.5 * Math.sin(2 * Math.PI * baseFreq * t)
                    + 0.2 * Math.sin(2 * Math.PI * baseFreq * 2 * t)
                    + 0.1 * Math.sin(2 * Math.PI * baseFreq * 3 * t)
                    + (RANDOM.nextDouble() - 0.5) * 0.1;

            double s2 = 0.45 * Math.sin(2 * Math.PI * baseFreq * t + 0.1)
                    + 0.18 * Math.sin(2 * Math.PI * baseFreq * 2 * t + 0.15)
                    + 0.09 * Math.sin(2 * Math.PI * baseFreq * 3 * t + 0.2)
                    + (RANDOM.nextDouble() - 0.5) * 0.08;

            List<Double> row = new ArrayList<>(2);
            row.add(s1);
            row.add(s2);
            signal.add(row);
        }
        return signal;
    }

    /** 随机解析一条 MIT-BIH 记录 */
    public static ParsedRecord parseRandomRecord() {
        return parseRandomRecord(0, 0);
    }

    /** 随机解析一条 MIT-BIH 记录，支持时间窗口 */
    public static ParsedRecord parseRandomRecord(int startSec, int durationSec) {
        SampleRecord selected = SAMPLE_ECG_RECORDS.get(RANDOM.nextInt(SAMPLE_ECG_RECORDS.size()));

        int fs = 128;
        String[] leadNames = {"ECG1", "ECG2"};

        List<List<Double>> signal = generateECGSignal212(fs, 30);

        // 时间窗口切片
        int startSample = Math.max(0, startSec) * fs;
        int endSample = durationSec > 0 ? startSample + durationSec * fs : signal.size();
        if (startSample > signal.size()) startSample = 0;
        if (endSample > signal.size()) endSample = signal.size();
        if (endSample <= startSample) endSample = signal.size();

        List<List<Double>> sliced = new ArrayList<>(
                signal.subList(startSample, endSample));

        ParsedRecord record = new ParsedRecord();
        record.recordName = selected.name;
        record.samplingRate = fs > 0 ? fs : 250;
        record.leadNames = leadNames;
        record.signal = sliced;
        record.annotations = new ArrayList<>();
        return record;
    }
}
