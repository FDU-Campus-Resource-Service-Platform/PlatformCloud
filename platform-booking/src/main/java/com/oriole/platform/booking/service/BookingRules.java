package com.oriole.platform.booking.service;

import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.common.core.exception.ServiceException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("booking")
public record BookingRules(
        @DefaultValue("0") @Min(0) @Max(23) int openHour,
        @DefaultValue("24") @Min(1) @Max(24) int closeHour,
        @DefaultValue("0") @Min(0) int advanceDays,
        @DefaultValue("0") @Min(0) int maxMinutes,
        @DefaultValue("15") @Min(0) @Max(1440) int checkInEarlyMinutes,
        @DefaultValue("15") @Min(1) @Max(1440) int graceMinutes,
        @DefaultValue("15") @Min(0) @Max(1440) int reminderMinutes) {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(BookingRules.class)
    static class Registration {}

    public BookingRules {
        if (closeHour <= openHour) {
            throw new IllegalArgumentException("booking.close-hour must exceed booking.open-hour");
        }
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
    }

    public void validateInterval(LocalDateTime start, LocalDateTime end) {
        LocalDateTime now = now();
        if (start.getNano() != 0 || end.getNano() != 0 || !end.isAfter(start) || !start.isAfter(now)
                || end.getYear() > 9999) {
            throw new ServiceException(SeatError.INVALID_INTERVAL);
        }
        var day = start.toLocalDate().atStartOfDay();
        if ((advanceDays > 0 && start.toLocalDate().isAfter(now.toLocalDate().plusDays(advanceDays)))
                || (maxMinutes > 0 && Duration.between(start, end).getSeconds() > maxMinutes * 60L)
                || ((openHour > 0 || closeHour < 24)
                    && (start.isBefore(day.plusHours(openHour)) || end.isAfter(day.plusHours(closeHour))))) {
            throw new ServiceException(SeatError.OUTSIDE_HOURS);
        }
    }
}
