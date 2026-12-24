package com.oriole.platform.support.api;

import com.oriole.platform.common.api.R;
import com.oriole.platform.support.api.SupportModels.AuditEventRequest;
import com.oriole.platform.support.api.SupportModels.AuditEventView;
import com.oriole.platform.support.api.SupportModels.NotificationRequest;
import com.oriole.platform.support.api.SupportModels.NotificationView;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "platform-support-service")
public interface SupportClient {

    @PostMapping("/api/support/internal/publications")
    R<String> publish(@RequestHeader("X-Platform-Internal-Token") String token,
            @RequestBody SupportModels.Publication publication);

    @PostMapping("/api/support/internal/notifications")
    R<NotificationView> sendNotification(
            @RequestHeader("X-Platform-Internal-Token") String token,
            @RequestBody NotificationRequest request);

    @PostMapping("/api/support/internal/audit-events")
    R<AuditEventView> recordAuditEvent(
            @RequestHeader("X-Platform-Internal-Token") String token,
            @RequestBody AuditEventRequest request);

    @GetMapping("/api/support/users/{userId}/notifications")
    R<List<NotificationView>> inbox(@PathVariable("userId") long userId,
            @RequestParam("page") long page, @RequestParam("size") long size,
            @RequestHeader("Authorization") String authorization);
}
