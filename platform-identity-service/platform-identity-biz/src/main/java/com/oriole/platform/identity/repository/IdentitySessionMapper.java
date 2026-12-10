package com.oriole.platform.identity.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.identity.domain.IdentitySession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface IdentitySessionMapper extends BaseMapper<IdentitySession> {

    @Select("SELECT * FROM identity_sessions WHERE token_hash = #{tokenHash} LIMIT 1")
    IdentitySession selectByTokenHash(String tokenHash);

    @Update("UPDATE identity_sessions SET revoked_at = CURRENT_TIMESTAMP WHERE user_id = #{userId} AND revoked_at IS NULL")
    int revokeByUserId(long userId);
}
