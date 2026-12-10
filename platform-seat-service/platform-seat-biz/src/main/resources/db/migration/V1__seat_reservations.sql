CREATE TABLE seat_reservation_locks (
    seat_id BIGINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

CREATE TABLE seat_reservations (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    seat_id BIGINT NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    CONSTRAINT ck_reservation_interval CHECK (starts_at < ends_at)
) ENGINE=InnoDB;

CREATE INDEX idx_reservations_seat_interval ON seat_reservations (seat_id, starts_at, ends_at);
CREATE INDEX idx_reservations_user_start ON seat_reservations (user_id, starts_at, id);
