package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.UserEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {

    /** 行锁：锁定学生/用户行，用于串行化同一学生的并发下单与调课冲突校验 */
    @Select("SELECT id FROM `user` WHERE id = #{id} FOR UPDATE")
    Long lockById(@Param("id") Long id);

    /** 显式同时写 status 与 freeze_until（freezeUntil 传 null 会真的把列置 NULL） */
    @Update("UPDATE `user` SET status = #{status}, freeze_until = #{freezeUntil} WHERE id = #{id}")
    int updateStatusAndFreeze(@Param("id") Long id,
                              @Param("status") Integer status,
                              @Param("freezeUntil") LocalDateTime freezeUntil);

    /** 管理员手动禁用：只改 status，不碰 freeze_until（手动禁用不会被自动解冻任务处理） */
    @Update("UPDATE `user` SET status = #{status} WHERE id = #{id}")
    int updateStatusOnly(@Param("id") Long id, @Param("status") Integer status);

    /** 改密/找回/管理员重置后原子自增令牌版本，使改密前签发的旧 JWT 立即失效 */
    @Update("UPDATE `user` SET token_version = token_version + 1 WHERE id = #{id}")
    int incrementTokenVersion(@Param("id") Long id);

    /** 自动解冻候选：status=0 且 freeze_until 非空且已到期（手动禁用 freeze_until 为 NULL，不会被选中） */
    @Select("SELECT * FROM `user` WHERE status = 0 AND freeze_until IS NOT NULL AND freeze_until <= #{now}")
    List<UserEntity> selectExpiredFrozen(@Param("now") LocalDateTime now);

    /** 条件恢复：并发/重复扫描下只有一个线程能成功把冻结用户恢复为正常 */
    @Update("UPDATE `user` SET status = 1, freeze_until = NULL " +
            "WHERE id = #{id} AND status = 0 AND freeze_until IS NOT NULL AND freeze_until <= #{now}")
    int restoreIfExpired(@Param("id") Long id, @Param("now") LocalDateTime now);
}