package com.xdp.inv.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Locale;

@Component
@Slf4j
public class NumberToWordsUtil {

    private static final String[] DIGITS = {
            "không", "một", "hai", "ba", "bốn",
            "năm", "sáu", "bảy", "tám", "chín"
    };

    public static String toVietnameseWords(BigDecimal amount) {
        if (amount == null) {
            return "";
        }

        BigDecimal rounded = amount.setScale(0, RoundingMode.HALF_UP);
        BigInteger number = rounded.toBigInteger();

        if (number.signum() == 0) {
            return "Không đồng";
        }

        boolean negative = number.signum() < 0;
        String words = convertInteger(number.abs());

        if (negative) {
            words = "âm " + words;
        }

        return capitalize(words) + " đồng";
    }

    private static String convertInteger(BigInteger number) {
        String[] units = {
                "", " nghìn", " triệu", " tỷ",
                " nghìn tỷ", " triệu tỷ", " tỷ tỷ"
        };

        StringBuilder result = new StringBuilder();
        BigInteger thousand = BigInteger.valueOf(1000);
        int groupIndex = 0;

        while (number.compareTo(BigInteger.ZERO) > 0) {
            int group = number.mod(thousand).intValue();

            if (group != 0) {
                String groupWords = convertGroup(group);
                String unit = groupIndex < units.length
                        ? units[groupIndex]
                        : "";

                if (result.length() > 0) {
                    result.insert(0, " ");
                }

                result.insert(0, groupWords + unit);
            }

            number = number.divide(thousand);
            groupIndex++;
        }

        return result.toString().trim();
    }

    private static String convertGroup(int number) {
        int hundred = number / 100;
        int ten = (number % 100) / 10;
        int unit = number % 10;

        StringBuilder result = new StringBuilder();

        if (hundred > 0) {
            result.append(DIGITS[hundred]).append(" trăm");
        }

        if (ten > 1) {
            appendSpace(result);
            result.append(DIGITS[ten]).append(" mươi");

            if (unit == 1) {
                result.append(" mốt");
            } else if (unit == 5) {
                result.append(" lăm");
            } else if (unit > 0) {
                result.append(" ").append(DIGITS[unit]);
            }
        } else if (ten == 1) {
            appendSpace(result);
            result.append("mười");

            if (unit == 5) {
                result.append(" lăm");
            } else if (unit > 0) {
                result.append(" ").append(DIGITS[unit]);
            }
        } else if (unit > 0) {
            if (hundred > 0) {
                result.append(" lẻ");
            }
            appendSpace(result);
            result.append(DIGITS[unit]);
        }

        return result.toString().trim();
    }

    private static void appendSpace(StringBuilder builder) {
        if (builder.length() > 0) {
            builder.append(" ");
        }
    }

    private static String capitalize(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        return text.substring(0, 1).toUpperCase(Locale.forLanguageTag("vi"))
                + text.substring(1);
    }
}
