package com.tutor.platform.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;

/** 系统公告：公开查询（仅已发布）+ 管理员增删改查/发布/下线 */
public interface AnnouncementService {

    IPage<AnnouncementEntity> pagePublished(long page, long size);

    AnnouncementEntity detailPublished(Long id);

    IPage<AnnouncementEntity> adminPage(Integer status, long page, long size);

    Long create(Long adminId, AnnouncementSaveDTO dto);

    void update(Long id, AnnouncementSaveDTO dto);

    void changeStatus(Long id, Integer status);

    void delete(Long id);
}