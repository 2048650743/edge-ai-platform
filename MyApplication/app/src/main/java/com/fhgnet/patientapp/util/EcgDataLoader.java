package com.fhgnet.patientapp.util;

import android.content.res.AssetManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * ECG 数据加载器，从 assets/ecg_data/ 读取 .dat 文件
 * 解析方法与 Web 端 mitbihRecordParser.ts 一致
 * 支持 Format 212 (MIT-BIH) 和 Format 16 (标准 16-bit 小端)
 */
public class EcgDataLoader {

    private static final String ECG_DATA_DIR = "ecg_data";
    private static final Random RANDOM = new Random();

    /** 解析后的心电记录 */
    public static class ParsedRecord {
        public String recordName;
        public int samplingRate;
        public String[] leadNames;
        /** signal[leadIndex][sampleIndex] */
        public double[][] signal;
        public int format;
        public double gain;
        public int baseline;

        public ParsedRecord() {
            leadNames = new String[]{"ECG1", "ECG2"};
            samplingRate = 128;
            format = 212;
            gain = 200;
            baseline = 0;
        }
    }

    /**
     * 从 assets 中随机选择一个 .dat 文件并解析
     */
    public static ParsedRecord loadRandomRecord(AssetManager assetManager) throws IOException {
        String[] files = assetManager.list(ECG_DATA_DIR);
        if (files == null || files.length == 0) {
            throw new IOException("ecg_data 目录为空，请放入 .dat 文件");
        }

        // 只筛选 .dat 文件
        List<String> datFiles = new ArrayList<>();
        for (String f : files) {
            if (f.toLowerCase().endsWith(".dat")) {
                datFiles.add(f);
            }
        }
        if (datFiles.isEmpty()) {
            throw new IOException("未找到 .dat 文件");
        }

        String selected = datFiles.get(RANDOM.nextInt(datFiles.size()));
        return loadRecord(assetManager, selected);
    }

    /**
     * 从 assets 加载指定 .dat 文件
     */
    public static ParsedRecord loadRecord(AssetManager assetManager, String fileName) throws IOException {
        String path = ECG_DATA_DIR + "/" + fileName;
        ParsedRecord record = new ParsedRecord();
        record.recordName = fileName.replaceAll("\\.[^.]+$", "");

        try (InputStream is = assetManager.open(path)) {
            byte[] bytes = toByteArray(is);

            // MIT-BIH SVDB 默认参数：128Hz, format 212, 2 channels, gain=200
            // 尝试检测格式：看文件大小是否能被 3 整除（format 212）或 4 整除（format 16）
            if (bytes.length % 3 == 0) {
                record.format = 212;
                record.signal = decode212(bytes, record);
            } else if (bytes.length % 4 == 0) {
                record.format = 16;
                record.signal = decode16(bytes, record);
            } else {
                // 默认按 format 212 解析
                record.format = 212;
                record.signal = decode212(bytes, record);
            }
        }

        return record;
    }

    /**
     * 解码 MIT-BIH Format 212
     * 每 3 个字节包含 2 个 12-bit 样本（双通道交错）
     * byte[0] = 样本1 的低 8 位
     * byte[1] 低 4 位 = 样本1 的高 4 位
     * byte[1] 高 4 位 = 样本2 的低 4 位
     * byte[2] = 样本2 的高 8 位
     */
    private static double[][] decode212(byte[] bytes, ParsedRecord record) {
        int numTriples = bytes.length / 3;
        int fs = record.samplingRate > 0 ? record.samplingRate : 128;
        int durationSec = Math.max(10, numTriples / fs); // 至少 10 秒
        int maxSamples = durationSec * fs;
        if (maxSamples > numTriples) maxSamples = numTriples;

        double[][] signal = new double[2][maxSamples];
        int sampleIndex = 0;

        for (int i = 0; i + 2 < bytes.length && sampleIndex < maxSamples; i += 3) {
            int b0 = bytes[i] & 0xff;
            int b1 = bytes[i + 1] & 0xff;
            int b2 = bytes[i + 2] & 0xff;

            int s1 = ((b1 & 0x0f) << 8) | b0;
            int s2 = ((b1 & 0xf0) << 4) | b2;

            // 12-bit 有符号转换
            if (s1 > 2047) s1 -= 4096;
            if (s2 > 2047) s2 -= 4096;

            // 应用增益和基线校准
            double v1 = (s1 - record.baseline) / record.gain;
            double v2 = (s2 - record.baseline) / record.gain;

            signal[0][sampleIndex] = v1;
            signal[1][sampleIndex] = v2;
            sampleIndex++;
        }

        // 如果样本数不够，截断
        if (sampleIndex < maxSamples) {
            double[][] truncated = new double[2][sampleIndex];
            truncated[0] = Arrays.copyOf(signal[0], sampleIndex);
            truncated[1] = Arrays.copyOf(signal[1], sampleIndex);
            return truncated;
        }

        return signal;
    }

    /**
     * 解码 Format 16（标准 16-bit 小端有符号整数，双通道交错）
     */
    private static double[][] decode16(byte[] bytes, ParsedRecord record) {
        int nsig = 2;
        int bytesPerFrame = nsig * 2; // 每个样本帧 4 字节
        int numFrames = bytes.length / bytesPerFrame;

        int fs = record.samplingRate > 0 ? record.samplingRate : 128;
        int durationSec = Math.max(10, numFrames / fs);
        int maxFrames = durationSec * fs;
        if (maxFrames > numFrames) maxFrames = numFrames;

        double[][] signal = new double[2][maxFrames];

        for (int i = 0, frame = 0; i + bytesPerFrame <= bytes.length && frame < maxFrames; i += bytesPerFrame, frame++) {
            int s1 = (bytes[i + 1] << 8) | (bytes[i] & 0xff);
            int s2 = (bytes[i + 3] << 8) | (bytes[i + 2] & 0xff);

            // 转为 16-bit 有符号
            s1 = (short) s1;
            s2 = (short) s2;

            double v1 = (s1 - record.baseline) / record.gain;
            double v2 = (s2 - record.baseline) / record.gain;

            signal[0][frame] = v1;
            signal[1][frame] = v2;
        }

        return signal;
    }

    /**
     * 获取可用 ECG 文件的列表
     */
    public static List<String> listEcgFiles(AssetManager assetManager) throws IOException {
        String[] files = assetManager.list(ECG_DATA_DIR);
        List<String> datFiles = new ArrayList<>();
        if (files != null) {
            for (String f : files) {
                if (f.toLowerCase().endsWith(".dat")) {
                    datFiles.add(f);
                }
            }
        }
        return datFiles;
    }

    private static byte[] toByteArray(InputStream is) throws IOException {
        byte[] buffer = new byte[8192];
        int bytesRead;
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        while ((bytesRead = is.read(buffer)) != -1) {
            baos.write(buffer, 0, bytesRead);
        }
        return baos.toByteArray();
    }
}
