CREATE TABLE support_notifications (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recipient_user_id BIGINT NOT NULL,
    channel VARCHAR(32) NOT NULL DEFAULT 'IN_APP',
    title VARCHAR(200) NOT NULL,
    content CLOB NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'UNREAD',
    sent_at TIMESTAMP,
    read_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE support_audit_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    request_id VARCHAR(64),
    actor_user_id BIGINT,
    actor_name VARCHAR(128),
    module_code VARCHAR(64) NOT NULL,
    action_code VARCHAR(128) NOT NULL,
    target_type VARCHAR(64),
    target_id VARCHAR(128),
    outcome VARCHAR(24) NOT NULL,
    detail CLOB,
    occurred_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
