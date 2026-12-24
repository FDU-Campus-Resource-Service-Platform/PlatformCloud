CREATE TABLE classroom_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    application_id VARCHAR(36) NOT NULL,
    applicant_id BIGINT NOT NULL,
    actor_id BIGINT NULL,
    action_code VARCHAR(40) NOT NULL,
    status VARCHAR(32) NOT NULL,
    notice VARCHAR(160) NOT NULL,
    occurred_at DATETIME NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME NULL,
    delivered_at DATETIME NULL,
    UNIQUE KEY uk_classroom_transition (application_id, status)
) ENGINE=InnoDB;

CREATE INDEX idx_classroom_event_pending ON classroom_events(delivered_at, next_attempt_at, id);
CREATE INDEX idx_classroom_event_order ON classroom_events(application_id, delivered_at, id);
