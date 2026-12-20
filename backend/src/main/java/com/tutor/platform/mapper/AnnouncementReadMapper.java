package com.tutor.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tutor.platform.entity.AnnouncementReadEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AnnouncementReadMapper extends BaseMapper<AnnouncementReadEntity> {

    @Insert("INSERT IGNORE INTO announcement_read(announcement_id, user_id, read_time) " +
            "VALUES(#{announcementId}, #{userId}, NOW())")
    int insertIgnore(@Param("announcementId") Long announcementId, @Param("userId") Long userId);

    @Select("SELECT announcement_id FROM announcement_read WHERE user_id = #{userId}")
    List<Long> selectReadIds(@Param("userId") Long userId);
}