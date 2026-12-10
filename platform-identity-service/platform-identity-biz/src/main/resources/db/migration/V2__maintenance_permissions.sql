INSERT INTO identity_permissions (code, name, description)
SELECT 'maintenance:report', '物业故障报修', '提交报修并验收维修结果'
WHERE NOT EXISTS (SELECT 1 FROM identity_permissions WHERE code = 'maintenance:report');

INSERT INTO identity_permissions (code, name, description)
SELECT 'maintenance:dispatch', '物业工单派单', '分配维修人员'
WHERE NOT EXISTS (SELECT 1 FROM identity_permissions WHERE code = 'maintenance:dispatch');

INSERT INTO identity_permissions (code, name, description)
SELECT 'maintenance:operate', '物业工单维修', '查看分派工单并执行维修'
WHERE NOT EXISTS (SELECT 1 FROM identity_permissions WHERE code = 'maintenance:operate');

INSERT INTO identity_permissions (code, name, description)
SELECT 'maintenance:accept', '物业工单验收', '验收维修结果'
WHERE NOT EXISTS (SELECT 1 FROM identity_permissions WHERE code = 'maintenance:accept');

INSERT INTO identity_role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM identity_roles r
JOIN identity_permissions p
  ON p.code IN ('maintenance:report', 'maintenance:dispatch', 'maintenance:operate', 'maintenance:accept')
WHERE r.code = 'SYSTEM_ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM identity_role_permissions assignment
      WHERE assignment.role_id = r.id AND assignment.permission_id = p.id
  );
