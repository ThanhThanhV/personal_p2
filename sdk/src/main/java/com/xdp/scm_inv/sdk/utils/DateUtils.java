package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.utils.DateUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjuster;
import java.time.temporal.WeekFields;
import java.util.*;

@Slf4j
public class DateUtils extends DateUtil {

    public static final WeekFields DEFAULT_WEEK_FIELDS = WeekFields.ISO;
    public static final String PATTERN_DATE_FORMAT = "dd/MM/yyyy HH:mm:ss";
    public final static String PATTERN_DATE_FORMAT_DMY = "dd-MM-yyyy";
    public static final String PATTERN_DATE_FORMAT_DMY2 = "dd/MM/yyyy";
    public static final String PATTERN_DAY = "dd";
    public static final String PATTERN_MONTH = "MM";
    public static final String PATTERN_YEAR = "yyyy";

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd-MM-yyyy");

    public static Optional<Date> getStartOfDate(Date date) {
        if (date == null) {
            return Optional.empty();
        }

        LocalDate localDate = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return Optional.of(Date.from(localDate
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
        ));
    }

    public static Optional<Date> getEndOfDate(Date date) {
        if (date == null) {
            return Optional.empty();
        }

        LocalDate localDate = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return Optional.of(Date.from(localDate
                .plusDays(1)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .minusNanos(1)
        ));
    }

    public static LocalDateTime convertToLocalDateTime(String dateTimeString) {
        if (dateTimeString == null || dateTimeString.isEmpty()) {
            return null;
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(DEFAULT_DATE_FORMAT);
        OffsetDateTime offsetDateTime = OffsetDateTime.parse(dateTimeString, formatter);
        return offsetDateTime.toLocalDateTime();
    }

    public static Date convertToDate(String date) {
        return toDate(convertToLocalDateTime(date));
    }

    public static LocalDate getFirstDayOfWeek(LocalDate date) {
        return getFirstDayOfWeek(date, DEFAULT_WEEK_FIELDS);
    }

    public static LocalDate getFirstDayOfWeek(LocalDate date, WeekFields weekFields) {
        DayOfWeek isoFirstDayOfWeek = weekFields.getFirstDayOfWeek();
        return date.with(weekFields.dayOfWeek(), isoFirstDayOfWeek.getValue());
    }


    public static LocalDateTime getLocalDateTimeOf(Date date, TemporalAdjuster adjuster) {
        LocalDateTime localDateTime = toLocalDateTime(date);
        return localDateTime.with(adjuster);
    }

    public static Date toDate(LocalDateTime date) {
        ZoneId zoneId = ZoneId.of(DEFAULT_ZONE);
        return Date.from(date.atZone(zoneId).toInstant());
    }

    public static Date toDate(LocalDate date) {
        ZoneId zoneId = ZoneId.of(DEFAULT_ZONE);
        return Date.from(date.atStartOfDay(zoneId).toInstant());
    }

    public static LocalDateTime toLocalDateTime(Date date) {
        ZoneId zoneId = ZoneId.of(DEFAULT_ZONE);
        return date.toInstant().atZone(zoneId).toLocalDateTime();
    }

    public static String getWeek(Date date) {
        LocalDate localDate = date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return getWeek(localDate, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeekCurrent() {
        LocalDate localDate = new Date().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return getWeek(localDate, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeek(LocalDate date) {
        return getWeek(date, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeek(LocalDate date, WeekFields weekFields) {
        int weekOfYear = date.get(weekFields.weekOfWeekBasedYear());
        // Lay nam cua tuan (quan trong cho cac tuan dau/cuoi nam)
        int yearOfWeek = date.get(weekFields.weekBasedYear());
        return String.format("%d-W%02d", yearOfWeek, weekOfYear);
    }

    public static String getDay(Date date) {
        return DateUtils.formatDate(date, PATTERN_DAY);
    }

    public static String getMonth(Date date) {
        return DateUtils.formatDate(date, PATTERN_MONTH);
    }

    public static String getYear(Date date) {
        return DateUtils.formatDate(date, PATTERN_YEAR);
    }

    public static Date addDays(Date receiverDate, Integer days) {
        if (days == null || days <= 0) {
            return null;
        }
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(receiverDate);
        calendar.add(Calendar.DAY_OF_MONTH, days);
        return calendar.getTime();
    }

    public static List<String> formatDates(List<Date> dates) {
        if (ObjectUtils.isEmpty(dates)) {
            return List.of();
        }

        return dates.stream()
                .filter(Objects::nonNull)
                .map(date -> date.toInstant()
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .format(DATE_FORMATTER))
                .toList();
    }

    public static LocalDateTime startOfYear(LocalDateTime dateTime) {
        return dateTime.withDayOfYear(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
    }

    public static LocalDateTime endOfYear(LocalDateTime dateTime) {
        return dateTime.withDayOfYear(dateTime.toLocalDate().lengthOfYear())
                .withHour(23)
                .withMinute(59)
                .withSecond(59)
                .withNano(999_999_999);
    }
}
