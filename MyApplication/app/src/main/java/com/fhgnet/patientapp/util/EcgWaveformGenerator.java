package com.fhgnet.patientapp.util;

import java.util.Random;

/**
 * ECG 波形生成器，复刻 RN 端 ecgWaveform.ts
 */
public class EcgWaveformGenerator {

    private static final Random RANDOM = new Random();

    public static double[] generateECGWaveform(int length) {
        double[] signal = new double[length];
        int samplingRate = 250;
        int heartRate = 72;
        double beatInterval = samplingRate / (heartRate / 60.0);

        for (int i = 0; i < length; i++) {
            double t = i / (double) samplingRate;
            double beatPhase = (i % beatInterval) / beatInterval;
            double value = 0;

            if (beatPhase < 0.1) {
                double p = beatPhase / 0.1;
                value = 0.15 * Math.sin(p * Math.PI);
            } else if (beatPhase >= 0.15 && beatPhase < 0.18) {
                double q = (beatPhase - 0.15) / 0.03;
                value = -0.1 * Math.sin(q * Math.PI);
            } else if (beatPhase >= 0.18 && beatPhase < 0.25) {
                double r = (beatPhase - 0.18) / 0.07;
                if (r < 0.5) {
                    value = 0.8 * Math.sin(r * Math.PI);
                } else {
                    value = 0.8 * Math.sin((1 - r) * Math.PI);
                }
            } else if (beatPhase >= 0.25 && beatPhase < 0.30) {
                double s = (beatPhase - 0.25) / 0.05;
                value = -0.2 * Math.sin(s * Math.PI);
            } else if (beatPhase >= 0.35 && beatPhase < 0.55) {
                double tw = (beatPhase - 0.35) / 0.2;
                value = 0.25 * Math.sin(tw * Math.PI);
            } else {
                value = 0;
            }

            value += 0.02 * Math.sin(2 * Math.PI * 0.15 * t);
            value += 0.01 * Math.sin(2 * Math.PI * 0.25 * t);

            if (RANDOM.nextDouble() < 0.05) {
                value += (RANDOM.nextDouble() - 0.5) * 0.02;
            }

            signal[i] = value;
        }

        return signal;
    }

    public static double[] generateContinuousECG(int durationSec) {
        int samplingRate = 250;
        int totalSamples = samplingRate * durationSec;
        return generateECGWaveform(totalSamples);
    }

    /** 生成二维信号（多导联） */
    public static double[][] generateTwoLeadECG(int durationSec) {
        int samplingRate = 128;
        int numSamples = samplingRate * durationSec;
        double[][] signal = new double[numSamples][2];

        for (int i = 0; i < numSamples; i++) {
            double t = i / (double) samplingRate;
            double baseFreq = 1 + RANDOM.nextDouble() * 0.5;

            double s1 = 0.5 * Math.sin(2 * Math.PI * baseFreq * t)
                    + 0.2 * Math.sin(2 * Math.PI * baseFreq * 2 * t)
                    + 0.1 * Math.sin(2 * Math.PI * baseFreq * 3 * t)
                    + (RANDOM.nextDouble() - 0.5) * 0.1;

            double s2 = 0.45 * Math.sin(2 * Math.PI * baseFreq * t + 0.1)
                    + 0.18 * Math.sin(2 * Math.PI * baseFreq * 2 * t + 0.15)
                    + 0.09 * Math.sin(2 * Math.PI * baseFreq * 3 * t + 0.2)
                    + (RANDOM.nextDouble() - 0.5) * 0.08;

            signal[i][0] = s1;
            signal[i][1] = s2;
        }
        return signal;
    }
}
