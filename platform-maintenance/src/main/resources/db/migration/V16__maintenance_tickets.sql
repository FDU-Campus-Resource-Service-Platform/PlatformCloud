CREATE TABLE maintenance_tickets (
    id BIGINT NOT NULL AUTO_INCREMENT,
    reporter_user_id BIGINT NOT NULL,
    assigned_technician_user_id BIGINT NULL,
    room_id BIGINT NOT NULL,
    seat_id BIGINT NULL,
    title VARCHAR(128) NOT NULL,
    description VARCHAR(4000) NOT NULL,
    urgency VARCHAR(24) NOT NULL,
    status VARCHAR(32) NOT NULL,
    deadline_at DATETIME NOT NULL,
    escalated_at DATETIME NULL,
    escalation_level INT NOT NULL DEFAULT 0,
    repair_note VARCHAR(2000) NULL,
    acceptance_comment VARCHAR(2000) NULL,
    closed_at DATETIME NULL,
    rating INT NULL,
    evaluation_comment VARCHAR(2000) NULL,
    evaluated_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_maintenance_tickets_reporter (reporter_user_id, id),
    KEY idx_maintenance_tickets_assignee (assigned_technician_user_id, status, id),
    KEY idx_maintenance_tickets_dispatch (status, deadline_at, id),
    KEY idx_maintenance_tickets_escalation (escalated_at, deadline_at, id)
) ENGINE=InnoDB;

CREATE TABLE maintenance_ticket_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    ticket_id BIGINT NOT NULL,
    actor_user_id BIGINT NULL,
    action VARCHAR(32) NOT NULL,
    from_status VARCHAR(32) NULL,
    to_status VARCHAR(32) NULL,
    comment VARCHAR(2000) NULL,
    occurred_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_maintenance_ticket_events_ticket (ticket_id, id)
) ENGINE=InnoDB;

CREATE TABLE maintenance_room_block_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    ticket_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    blocked TINYINT(1) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error VARCHAR(128) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_maintenance_room_block_outbox_pending (status, next_attempt_at, id)
) ENGINE=InnoDB;
