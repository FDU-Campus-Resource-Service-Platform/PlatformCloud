-- 只登记权限码。具体用户、岗位和授权由管理员维护。
INSERT INTO identity_permissions (code, name) VALUES
    ('classroom:apply', '提交及管理本人教室申请'),
    ('classroom:review:first', '教室申请初审'),
    ('classroom:review:final', '教室申请终审'),
    ('maintenance:report', '提交物业报修'),
    ('maintenance:dispatch', '查看并指派物业工单'),
    ('maintenance:operate', '处理本人维修工单'),
    ('maintenance:accept', '物业工单验收');
