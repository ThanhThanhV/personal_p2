package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.utils.DateUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjuster;
import java.time.temporal.WeekFields;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
public class DateUtils extends DateUtil {

    public static final WeekFields DEFAULT_WEEK_FIELDS = WeekFields.ISO;

    public static final String DEFAULT_ZONE = "Asia/Ho_Chi_Minh";

    public static final String DEFAULT_DATE_FORMAT = "yyyy-MM-dd'T'HH:mm:ssZ";

    public static final String PATTERN_DATE_FORMAT = "dd/MM/yyyy HH:mm:ss";

    public static final String PATTERN_DATE_FORMAT_DMY = "dd-MM-yyyy";

    public static final String PATTERN_DATE_FORMAT_DMY2 = "dd/MM/yyyy";

    public static final String PATTERN_DAY = "dd";

    public static final String PATTERN_MONTH = "MM";

    public static final String PATTERN_YEAR = "yyyy";

    public static final ZoneId DEFAULT_ZONE_ID = ZoneId.of(DEFAULT_ZONE);

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern(PATTERN_DATE_FORMAT_DMY);

    public static Optional<Instant> getStartOfDate(Instant date) {
        if (date == null) {
            return Optional.empty();
        }

        LocalDate localDate = date
                .atZone(DEFAULT_ZONE_ID)
                .toLocalDate();

        return Optional.of(
                localDate
                        .atStartOfDay(DEFAULT_ZONE_ID)
                        .toInstant()
        );
    }

    public static Optional<Instant> getEndOfDate(Instant date) {
        if (date == null) {
            return Optional.empty();
        }

        LocalDate localDate = date
                .atZone(DEFAULT_ZONE_ID)
                .toLocalDate();

        return Optional.of(
                localDate
                        .plusDays(1)
                        .atStartOfDay(DEFAULT_ZONE_ID)
                        .toInstant()
                        .minusNanos(1)
        );
    }

    public static LocalDateTime convertToLocalDateTime(String dateTimeString) {
        if (dateTimeString == null || dateTimeString.isBlank()) {
            return null;
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(DEFAULT_DATE_FORMAT);

        OffsetDateTime offsetDateTime = OffsetDateTime.parse(
                dateTimeString,
                formatter
        );

        return offsetDateTime.toLocalDateTime();
    }

    public static Instant convertToDate(String date) {
        LocalDateTime localDateTime = convertToLocalDateTime(date);

        if (localDateTime == null) {
            return null;
        }

        return toDate(localDateTime);
    }

    public static LocalDate getFirstDayOfWeek(LocalDate date) {
        return getFirstDayOfWeek(date, DEFAULT_WEEK_FIELDS);
    }

    public static LocalDate getFirstDayOfWeek(
            LocalDate date,
            WeekFields weekFields
    ) {
        if (date == null) {
            return null;
        }

        WeekFields fields = weekFields == null
                ? DEFAULT_WEEK_FIELDS
                : weekFields;

        DayOfWeek firstDayOfWeek = fields.getFirstDayOfWeek();

        return date.with(fields.dayOfWeek(), firstDayOfWeek.getValue());
    }

    public static LocalDateTime getLocalDateTimeOf(
            Instant date,
            TemporalAdjuster adjuster
    ) {
        if (date == null || adjuster == null) {
            return null;
        }

        LocalDateTime localDateTime = toLocalDateTime(date);

        return localDateTime.with(adjuster);
    }

    public static Instant toDate(LocalDateTime date) {
        if (date == null) {
            return null;
        }

        return date
                .atZone(DEFAULT_ZONE_ID)
                .toInstant();
    }

    public static Instant toDate(LocalDate date) {
        if (date == null) {
            return null;
        }

        return date
                .atStartOfDay(DEFAULT_ZONE_ID)
                .toInstant();
    }

    public static LocalDateTime toLocalDateTime(Instant date) {
        if (date == null) {
            return null;
        }

        return date
                .atZone(DEFAULT_ZONE_ID)
                .toLocalDateTime();
    }

    public static String getWeek(Instant date) {
        if (date == null) {
            return null;
        }

        LocalDate localDate = date
                .atZone(DEFAULT_ZONE_ID)
                .toLocalDate();

        return getWeek(localDate, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeekCurrent() {
        LocalDate localDate = Instant.now()
                .atZone(DEFAULT_ZONE_ID)
                .toLocalDate();

        return getWeek(localDate, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeek(LocalDate date) {
        return getWeek(date, DEFAULT_WEEK_FIELDS);
    }

    public static String getWeek(
            LocalDate date,
            WeekFields weekFields
    ) {
        if (date == null) {
            return null;
        }

        WeekFields fields = weekFields == null
                ? DEFAULT_WEEK_FIELDS
                : weekFields;

        int weekOfYear = date.get(fields.weekOfWeekBasedYear());

        int yearOfWeek = date.get(fields.weekBasedYear());

        return String.format("%d-W%02d", yearOfWeek, weekOfYear);
    }

    public static String getDay(Instant date) {
        return formatDate(date, PATTERN_DAY);
    }

    public static String getMonth(Instant date) {
        return formatDate(date, PATTERN_MONTH);
    }

    public static String getYear(Instant date) {
        return formatDate(date, PATTERN_YEAR);
    }

    public static String formatDate(
            Instant date,
            String pattern
    ) {
        if (date == null || pattern == null || pattern.isBlank()) {
            return null;
        }

        return date
                .atZone(DEFAULT_ZONE_ID)
                .format(DateTimeFormatter.ofPattern(pattern));
    }

    public static Instant addDays(
            Instant receiverDate,
            Integer days
    ) {
        if (receiverDate == null || days == null) {
            return null;
        }

        return receiverDate.plus(days, ChronoUnit.DAYS);
    }

    public static Instant addMonths(
            Instant receiverDate,
            Integer months
    ) {
        if (receiverDate == null || months == null) {
            return null;
        }

        return receiverDate
                .atZone(DEFAULT_ZONE_ID)
                .plusMonths(months)
                .toInstant();
    }

    public static Instant addYears(
            Instant receiverDate,
            Integer years
    ) {
        if (receiverDate == null || years == null) {
            return null;
        }

        return receiverDate
                .atZone(DEFAULT_ZONE_ID)
                .plusYears(years)
                .toInstant();
    }

    public static List<String> formatDates(List<Instant> dates) {
        if (ObjectUtils.isEmpty(dates)) {
            return List.of();
        }

        return dates.stream()
                .filter(Objects::nonNull)
                .map(date -> date
                        .atZone(DEFAULT_ZONE_ID)
                        .toLocalDate()
                        .format(DATE_FORMATTER))
                .toList();
    }

    public static LocalDateTime startOfYear(LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }

        return dateTime.withDayOfYear(1)
                .withHour(0)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
    }

    public static LocalDateTime endOfYear(LocalDateTime dateTime) {
        if (dateTime == null) {
            return null;
        }

        return dateTime.withDayOfYear(dateTime.toLocalDate().lengthOfYear())
                .withHour(23)
                .withMinute(59)
                .withSecond(59)
                .withNano(999_999_999);
    }

    public static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

}