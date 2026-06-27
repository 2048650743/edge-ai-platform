package com.fhgnet.patientapp.util;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 日期格式化工具
 */
public class DateUtils {

    private static final String[] INPUT_FORMATS = {
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
    };

    private static final String OUTPUT_FORMAT = "yyyy-MM-dd HH:mm";
    private static final String DATE_FORMAT = "yyyy-MM-dd";
    private static final String TIME_FORMAT = "HH:mm";

    public static Date parse(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) return null;
        for (String fmt : INPUT_FORMATS) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(fmt, Locale.US);
                sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
                return sdf.parse(dateStr);
            } catch (ParseException ignored) {
            }
        }
        // 尝试本地时区
        for (String fmt : INPUT_FORMATS) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(fmt, Locale.US);
                return sdf.parse(dateStr);
            } catch (ParseException ignored) {
            }
        }
        return null;
    }

    public static String formatDateTime(String dateStr) {
        Date date = parse(dateStr);
        if (date == null) return dateStr != null ? dateStr : "";
        SimpleDateFormat sdf = new SimpleDateFormat(OUTPUT_FORMAT, Locale.getDefault());
        return sdf.format(date);
    }

    public static String formatDate(String dateStr) {
        Date date = parse(dateStr);
        if (date == null) return dateStr != null ? dateStr : "";
        SimpleDateFormat sdf = new SimpleDateFormat(DATE_FORMAT, Locale.getDefault());
        return sdf.format(date);
    }

    public static String formatTime(String dateStr) {
        Date date = parse(dateStr);
        if (date == null) return dateStr != null ? dateStr : "";
        SimpleDateFormat sdf = new SimpleDateFormat(TIME_FORMAT, Locale.getDefault());
        return sdf.format(date);
    }

    /** 相对时间，如 "刚刚"、"3分钟前"、"2小时前"、"1天前" */
    public static String formatRelative(String dateStr) {
        Date date = parse(dateStr);
        if (date == null) return dateStr != null ? dateStr : "";
        long diff = System.currentTimeMillis() - date.getTime();
        long seconds = diff / 1000;
        if (seconds < 60) return "刚刚";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + "分钟前";
        long hours = minutes / 60;
        if (hours < 24) return hours + "小时前";
        long days = hours / 24;
        if (days < 30) return days + "天前";
        return formatDate(dateStr);
    }
}
