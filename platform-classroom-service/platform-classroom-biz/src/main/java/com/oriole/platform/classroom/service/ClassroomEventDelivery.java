package com.oriole.platform.classroom.service;

import com.oriole.platform.classroom.repository.ClassroomEventMapper;
import com.oriole.platform.classroom.repository.ClassroomEventMapper.Event;
import com.oriole.platform.support.api.SupportClient;
import com.oriole.platform.support.api.SupportModels.AuditEventRequest;
import com.oriole.platform.support.api.SupportModels.NotificationRequest;
import com.oriole.platform.support.api.SupportModels.Publication;
import feign.FeignException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class ClassroomEventDelivery {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final ClassroomEventMapper events;
    private final SupportClient support;
    private final String token;

    public ClassroomEventDelivery(ClassroomEventMapper events, SupportClient support,
            @Value("${support.internal-token:}") String token) {
        this.events = events;
        this.support = support;
        this.token = token;
        if (token.isBlank()) {
            log.warn("classroom event delivery paused. reason=missing_support_token");
        }
    }

    @Scheduled(fixedDelayString = "${classroom.event-scan-ms:3000}")
    public void dispatch() {
        if (token.isBlank()) {
            return;
        }
        var batch = events.due(LocalDateTime.now(ZONE));
        if (batch.isEmpty()) {
            return;
        }
        long started = System.nanoTime();
        int completed = 0;
        log.info("classroom event delivery started. count={}", batch.size());
        for (Event event : batch) {
            completed += publish(event);
        }
        log.info("classroom event delivery finished. count={} completed={} elapsedMs={}",
                batch.size(), completed, (System.nanoTime() - started) / 1_000_000);
    }

    private int publish(Event event) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        long delay = Math.min(300, 10L << Math.min(event.attempts(), 5));
        if (events.claim(event.id(), event.attempts(), now, now.plusSeconds(delay)) == 0) {
            return 0;
        }
        // 每份申请只会进入每个状态一次。申请用途和审批意见仅保留在业务库内。
        String requestId = event.applicationId() + ":" + event.status().name();
        var notice = new NotificationRequest(event.applicantId(), "整教室预约进度",
                event.notice() + " 申请编号 " + event.applicationId(), "IN_APP");
        var audit = new AuditEventRequest(requestId, event.actorId(), null, "M2", event.actionCode(),
                "CLASSROOM_APPLICATION", event.applicationId(), "SUCCESS",
                Map.of("status", event.status().name()), event.occurredAt());
        try {
            var receipt = support.publish(token, new Publication(notice, audit));
            if (receipt != null && Integer.valueOf(200).equals(receipt.code()) && requestId.equals(receipt.data())) {
                return events.complete(event.id(), event.attempts() + 1, LocalDateTime.now(ZONE));
            }
            log.warn("classroom event receipt invalid. eventId={} code={}", event.id(),
                    receipt == null ? null : receipt.code());
        } catch (FeignException e) {
            log.warn("classroom event retry scheduled. eventId={} delaySeconds={}", event.id(), delay, e);
        }
        return 0;
    }
}
