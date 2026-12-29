package com.oriole.platform.notification.api;

import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationModels.NotificationView;
import com.oriole.platform.notification.api.NotificationModels.Publication;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;

/** 发送站内信。需要重试的业务事件使用 publish 一并记录审计。 */
@Validated
public interface NotificationPublisher {

    String publish(@NotNull @Valid Publication publication);

    NotificationView sendNotification(@NotNull @Valid NotificationRequest request);
}
