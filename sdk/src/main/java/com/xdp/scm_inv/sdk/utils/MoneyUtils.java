package com.xdp.scm_inv.sdk.utils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;

public final class MoneyUtils {

    private static final DecimalFormatSymbols VN_SYMBOLS;
    private static final DecimalFormat MONEY_FORMAT;

    private static final String[] NUMBERS = {
            "không", "một", "hai", "ba", "bốn",
            "năm", "sáu", "bảy", "tám", "chín"
    };

    private static final String[] UNITS = {
            "", "nghìn", "triệu", "tỷ"
    };

    static {
        VN_SYMBOLS = new DecimalFormatSymbols();
        VN_SYMBOLS.setGroupingSeparator('.');
        VN_SYMBOLS.setDecimalSeparator(',');

        MONEY_FORMAT = new DecimalFormat("#,###.##", VN_SYMBOLS);
        MONEY_FORMAT.setGroupingSize(3);
        MONEY_FORMAT.setMaximumFractionDigits(2);
    }

    private MoneyUtils() {
    }

    /**
     * Nhan dinh dang Double / BigDecimal / Long / Integer
     */
    public static String format(Number value) {
        if (value == null) return "";

        BigDecimal data = toBigDecimal(value).stripTrailingZeros();
        return MONEY_FORMAT.format(data);
    }

    private static BigDecimal toBigDecimal(Number value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Double || value instanceof Float) {
            return BigDecimal.valueOf(value.doubleValue());
        }
        if (value instanceof Long || value instanceof Integer) {
            return BigDecimal.valueOf(value.longValue());
        }
        return new BigDecimal(value.toString());
    }

    public static String toVietnameseWords(Number value) {
        if (value == null) return "";

        BigDecimal amount = toBigDecimal(value).setScale(0, RoundingMode.DOWN);
        long number = amount.longValue();

        if (number == 0) {
            return "Không đồng";
        }

        return capitalize(readNumber(number) + " đồng");
    }

    private static String readNumber(long number) {
        if (number == 0) return "không";

        StringBuilder result = new StringBuilder();
        int unitIndex = 0;

        while (number > 0) {
            int block = (int) (number % 1000);
            if (block > 0) {
                String blockText = readBlock(block);
                if (!blockText.isEmpty()) {
                    result.insert(0, blockText + " " + UNITS[unitIndex] + " ");
                }
            }
            number /= 1000;
            unitIndex++;
        }

        return result.toString().trim();
    }

    private static String readBlock(int number) {
        int hundred = number / 100;
        int tenUnit = number % 100;
        int ten = tenUnit / 10;
        int unit = tenUnit % 10;

        StringBuilder result = new StringBuilder();

        if (hundred > 0) {
            result.append(NUMBERS[hundred]).append(" trăm");
            if (tenUnit > 0) result.append(" ");
        }

        if (ten > 1) {
            result.append(NUMBERS[ten]).append(" mươi");
            if (unit == 1) result.append(" mốt");
            else if (unit == 5) result.append(" lăm");
            else if (unit > 0) result.append(" ").append(NUMBERS[unit]);
        } else if (ten == 1) {
            result.append("mười");
            if (unit == 5) result.append(" lăm");
            else if (unit > 0) result.append(" ").append(NUMBERS[unit]);
        } else if (ten == 0 && unit > 0) {
            if (hundred > 0) result.append("lẻ ");
            result.append(NUMBERS[unit]);
        }

        return result.toString().trim();
    }

    private static String capitalize(String text) {
        if (text.isEmpty()) return text;
        return text.substring(0, 1).toUpperCase() + text.substring(1);
    }

}
