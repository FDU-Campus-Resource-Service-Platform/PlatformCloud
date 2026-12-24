package com.oriole.platform.classroom.api;

/** M2 调用 D 的 authorize 接口时使用的权限码。由 D 将权限分配给实际岗位。 */
public final class ClassroomPermissions {
    private ClassroomPermissions() {}

    /** 提交申请、查看和撤销本人申请。 */
    public static final String APPLY = "classroom:apply";
    /** 查询初审待办、执行初审。 */
    public static final String REVIEW_FIRST = "classroom:review:first";
    /** 查询终审待办、执行终审。 */
    public static final String REVIEW_FINAL = "classroom:review:final";
}
