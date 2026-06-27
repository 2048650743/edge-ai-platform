package com.fhgnet.patientapp.util;

import java.util.Random;

/**
 * MIT-BIH 记录解析器（模拟），复刻 RN 端 mitbihRecordParser.ts
 */
public class MitbihParser {

    public static class ParsedRecord {
        public String recordName;
        public int samplingRate;
        public String[] leadNames;
        public double[][] signal;
    }

    private static final String[][] SAMPLE_RECORDS = {
            {"100", "N", "正常"}, {"101", "N", "正常"}, {"102", "N", "正常"},
            {"103", "N", "正常"}, {"104", "N", "正常"}, {"105", "S", "室上性"},
            {"106", "S", "室上性"}, {"107", "V", "室性"}, {"108", "V", "室性"},
            {"109", "V", "室性"}, {"111", "N", "正常"}, {"112", "N", "正常"},
            {"113", "N", "正常"}, {"114", "N", "正常"}, {"115", "N", "正常"},
            {"116", "N", "正常"}, {"117", "N", "正常"}, {"118", "V", "室性"},
            {"119", "V", "室性"}, {"121", "N", "正常"}, {"122", "N", "正常"},
            {"123", "N", "正常"}, {"124", "N", "正常"}, {"200", "V", "室性"},
            {"201", "V", "室性"}, {"202", "S", "室上性"}, {"203", "V", "室性"},
            {"205", "S", "室上性"}, {"207", "V", "室性"}, {"208", "V", "室性"},
            {"209", "N", "正常"}, {"210", "V", "室性"}, {"212", "N", "正常"},
            {"213", "V", "室性"}, {"214", "V", "室性"}, {"215", "S", "室上性"},
            {"217", "V", "室性"}, {"219", "N", "正常"}, {"220", "V", "室性"},
            {"221", "V", "室性"}, {"222", "N", "正常"}, {"223", "N", "正常"},
            {"228", "V", "室性"}, {"230", "N", "正常"}, {"231", "N", "正常"},
            {"232", "N", "正常"}, {"233", "V", "室性"}, {"234", "N", "正常"},
    };

    private static final Random RANDOM = new Random();

    public static ParsedRecord parseRandomMitbihRecord(int startSec, int durationSec) {
        String[] selected = SAMPLE_RECORDS[RANDOM.nextInt(SAMPLE_RECORDS.length)];
        String recordName = selected[0];

        int fs = 128;
        int actualDuration = 30;
        double[][] fullSignal = EcgWaveformGenerator.generateTwoLeadECG(actualDuration);

        int startSample = Math.max(0, startSec) * fs;
        int endSample = durationSec > 0 ? startSample + durationSec * fs : fullSignal.length;
        if (endSample > fullSignal.length) endSample = fullSignal.length;
        if (startSample >= endSample) startSample = 0;

        double[][] sliced = new double[endSample - startSample][];
        System.arraycopy(fullSignal, startSample, sliced, 0, sliced.length);

        ParsedRecord record = new ParsedRecord();
        record.recordName = recordName;
        record.samplingRate = fs;
        record.leadNames = new String[]{"ECG1", "ECG2"};
        record.signal = sliced;
        return record;
    }

    public static ParsedRecord parseRandomMitbihRecord() {
        return parseRandomMitbihRecord(0, 0);
    }

    /** 获取记录对应的分类 */
    public static String getRecordClass(String recordName) {
        for (String[] rec : SAMPLE_RECORDS) {
            if (rec[0].equals(recordName)) return rec[1];
        }
        return "N";
    }
}
