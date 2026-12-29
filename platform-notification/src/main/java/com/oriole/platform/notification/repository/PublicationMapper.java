package com.oriole.platform.notification.repository;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PublicationMapper {
    record PublicationState(String fingerprint, int delivered) {}

    @Insert("""
            INSERT INTO support_publications(module_code, request_id, fingerprint)
            VALUES (#{module}, #{requestId}, #{fingerprint})
            ON DUPLICATE KEY UPDATE request_id = request_id
            """)
    void ensure(String module, String requestId, String fingerprint);

    @Select("""
            SELECT fingerprint, delivered FROM support_publications
            WHERE module_code = #{module} AND request_id = #{requestId} FOR UPDATE
            """)
    PublicationState lock(String module, String requestId);

    @Update("""
            UPDATE support_publications SET delivered = 1
            WHERE module_code = #{module} AND request_id = #{requestId}
            """)
    void markDelivered(String module, String requestId);
}
