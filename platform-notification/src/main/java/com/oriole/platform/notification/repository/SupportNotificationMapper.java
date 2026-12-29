package com.oriole.platform.notification.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.notification.domain.SupportNotification;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SupportNotificationMapper extends BaseMapper<SupportNotification> {

    @Select("SELECT * FROM support_notifications WHERE recipient_user_id = #{userId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<SupportNotification> selectInbox(@Param("userId") long userId, @Param("limit") int limit,
            @Param("offset") long offset);

    @Update("UPDATE support_notifications SET status = 'READ', read_at = CURRENT_TIMESTAMP WHERE id = #{id} AND recipient_user_id = #{userId} AND status = 'UNREAD'")
    int markRead(@Param("id") long id, @Param("userId") long userId);
}
