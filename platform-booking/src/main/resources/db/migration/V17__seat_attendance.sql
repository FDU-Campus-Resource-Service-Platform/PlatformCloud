-- 迁移前的预约没有签到约定，保留占用和历史，免于自动判违约。
ALTER TABLE seat_reservations ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'LEGACY';
ALTER TABLE seat_reservations ADD COLUMN check_in_from DATETIME;
ALTER TABLE seat_reservations ADD COLUMN deadline DATETIME;
ALTER TABLE seat_reservations ADD COLUMN checked_in_at DATETIME;
ALTER TABLE seat_reservations ADD COLUMN released_at DATETIME;
ALTER TABLE seat_reservations ADD COLUMN reminded_at DATETIME;
CREATE INDEX idx_seat_deadline ON seat_reservations (status, deadline);
CREATE INDEX idx_seat_reminder ON seat_reservations (status, reminded_at, starts_at);

CREATE TABLE seat_user_locks (
    user_id BIGINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
