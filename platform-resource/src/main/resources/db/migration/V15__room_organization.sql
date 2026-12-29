-- 空值表示全校开放。组织有效性由身份模块公开契约校验。
ALTER TABLE resource_rooms ADD COLUMN organization_id BIGINT NULL;
CREATE INDEX idx_resource_room_organization ON resource_rooms (organization_id);
