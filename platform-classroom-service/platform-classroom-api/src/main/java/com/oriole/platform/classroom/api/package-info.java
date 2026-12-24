/**
 * M2 整教室预约与审批。D 提供登录身份和权限判定，M2 按实际用户隔离申请人与两级审批人。
 * 只有 M1 对本申请和时段返回确认回执后，申请状态才会进入 CONFIRMED。
 * 具体请求与状态见 {@link com.oriole.platform.classroom.api.ClassroomModels}。
 */
package com.oriole.platform.classroom.api;
