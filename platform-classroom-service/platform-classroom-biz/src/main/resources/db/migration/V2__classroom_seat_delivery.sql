-- 终审状态本身就是持久化待投递标记，旧版积压的申请也会被扫描。
ALTER TABLE classroom_bookings ADD COLUMN seat_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE classroom_bookings ADD COLUMN seat_next_attempt_at DATETIME NULL;
CREATE INDEX idx_classroom_delivery ON classroom_bookings(status, seat_next_attempt_at, starts_at);
