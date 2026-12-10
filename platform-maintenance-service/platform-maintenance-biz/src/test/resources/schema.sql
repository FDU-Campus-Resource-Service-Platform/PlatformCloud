CREATE TABLE maintenance_tickets (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reporter_user_id BIGINT NOT NULL,
    assigned_technician_user_id BIGINT,
    room_id BIGINT NOT NULL,
    seat_id BIGINT,
    title VARCHAR(128) NOT NULL,
    description VARCHAR(4000) NOT NULL,
    urgency VARCHAR(24) NOT NULL,
    status VARCHAR(32) NOT NULL,
    deadline_at TIMESTAMP NOT NULL,
    escalated_at TIMESTAMP,
    escalation_level INT NOT NULL DEFAULT 0,
    repair_note VARCHAR(2000),
    acceptance_comment VARCHAR(2000),
    closed_at TIMESTAMP,
    rating INT,
    evaluation_comment VARCHAR(2000),
    evaluated_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE maintenance_ticket_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    actor_user_id BIGINT,
    action VARCHAR(32) NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32),
    comment VARCHAR(2000),
    occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE maintenance_room_block_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    blocked BOOLEAN NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error VARCHAR(128),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
