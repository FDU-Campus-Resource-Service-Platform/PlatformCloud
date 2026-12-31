package com.oriole.platform.booking.service;

import com.oriole.platform.booking.repository.ReservationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AttendanceTask {
    private final ReservationMapper reservations;
    private final AttendanceService attendance;
    private final BookingRules rules;

    @Scheduled(fixedDelayString = "${booking.scan-ms:30000}")
    public void scan() {
        long start = System.nanoTime();
        log.info("attendance scan started. task=attendance");
        var now = BookingRules.now();
        var ids = reservations.due(now, now.plusMinutes(rules.reminderMinutes()));
        int failed = 0;
        for (String id : ids) {
            try {
                attendance.process(id);
            } catch (RuntimeException failure) {
                failed++;
                log.error("attendance update failed. reservationId={}", id, failure);
            }
        }
        log.info("attendance scan finished. task=attendance count={} failed={} durationMs={}",
                ids.size(), failed, (System.nanoTime() - start) / 1_000_000);
    }
}
