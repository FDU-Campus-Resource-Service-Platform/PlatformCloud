CREATE TABLE support_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    request_id VARCHAR(64) NULL,
    actor_user_id BIGINT NULL,
    actor_name VARCHAR(128) NULL,
    module_code VARCHAR(64) NOT NULL,
    action_code VARCHAR(128) NOT NULL,
    target_type VARCHAR(64) NULL,
    target_id VARCHAR(128) NULL,
    outcome VARCHAR(24) NOT NULL,
    detail LONGTEXT NULL,
    occurred_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);
CREATE INDEX idx_support_audit_actor_time ON support_audit_events (actor_user_id, occurred_at);
CREATE INDEX idx_support_audit_target ON support_audit_events (target_type, target_id, occurred_at);
CREATE INDEX idx_support_audit_module_action ON support_audit_events (module_code, action_code, occurred_at);
