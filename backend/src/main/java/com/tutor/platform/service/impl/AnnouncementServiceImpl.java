package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * 系统公告实现：新建默认草稿（status=0），发布后公开接口才可见；置顶优先。
 */
@Service
@RequiredArgsConstructor
public class AnnouncementServiceImpl implements AnnouncementService {

    private final AnnouncementMapper announcementMapper;

    @Override
    public IPage<AnnouncementEntity> pagePublished(long page, long size) {
        LambdaQueryWrapper<AnnouncementEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(AnnouncementEntity::getStatus, 1)
                .orderByDesc(AnnouncementEntity::getPinned)
                .orderByDesc(AnnouncementEntity::getCreateTime)
                .orderByDesc(AnnouncementEntity::getId);
        return announcementMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
    }

    @Override
    public AnnouncementEntity detailPublished(Long id) {
        AnnouncementEntity a = id == null ? null : announcementMapper.selectById(id);
        if (a == null || a.getStatus() == null || a.getStatus() != 1) {
            throw new BizException(404, "公告不存在");
        }
        return a;
    }

    @Override
    public IPage<AnnouncementEntity> adminPage(Integer status, long page, long size) {
        if (status != null && status != 0 && status != 1) {
            throw new BizException(400, "公告状态只能为 0 或 1");
        }
        LambdaQueryWrapper<AnnouncementEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(status != null, AnnouncementEntity::getStatus, status)
                .orderByDesc(AnnouncementEntity::getPinned)
                .orderByDesc(AnnouncementEntity::getCreateTime)
                .orderByDesc(AnnouncementEntity::getId);
        return announcementMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
    }

    @Override
    public Long create(Long adminId, AnnouncementSaveDTO dto) {
        validate(dto);
        AnnouncementEntity a = new AnnouncementEntity();
        a.setTitle(dto.getTitle().trim());
        a.setContent(dto.getContent().trim());
        a.setPinned(dto.getPinned() == null ? 0 : dto.getPinned());
        a.setStatus(0); // 新建默认草稿
        a.setCreateBy(adminId);
        a.setCreateTime(LocalDateTime.now());
        announcementMapper.insert(a);
        return a.getId();
    }

    @Override
    public void update(Long id, AnnouncementSaveDTO dto) {
        AnnouncementEntity old = id == null ? null : announcementMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "公告不存在");
        }
        validate(dto);
        old.setTitle(dto.getTitle().trim());
        old.setContent(dto.getContent().trim());
        old.setPinned(dto.getPinned() == null ? 0 : dto.getPinned());
        old.setUpdateTime(LocalDateTime.now());
        announcementMapper.updateById(old);
    }

    @Override
    public void changeStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "公告状态只能为 0 或 1");
        }
        AnnouncementEntity old = id == null ? null : announcementMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "公告不存在");
        }
        AnnouncementEntity upd = new AnnouncementEntity();
        upd.setId(id);
        upd.setStatus(status);
        upd.setUpdateTime(LocalDateTime.now());
        announcementMapper.updateById(upd);
    }

    @Override
    public void delete(Long id) {
        AnnouncementEntity old = id == null ? null : announcementMapper.selectById(id);
        if (old == null) {
            throw new BizException(404, "公告不存在");
        }
        announcementMapper.deleteById(id);
    }

    private void validate(AnnouncementSaveDTO dto) {
        if (dto == null || !StringUtils.hasText(dto.getTitle())) {
            throw new BizException(400, "公告标题不能为空");
        }
        if (dto.getTitle().trim().length() > 100) {
            throw new BizException(400, "公告标题不能超过100字");
        }
        if (!StringUtils.hasText(dto.getContent())) {
            throw new BizException(400, "公告内容不能为空");
        }
        if (dto.getContent().trim().length() > 2000) {
            throw new BizException(400, "公告内容不能超过2000字");
        }
        if (dto.getPinned() != null && dto.getPinned() != 0 && dto.getPinned() != 1) {
            throw new BizException(400, "置顶标记只能为 0 或 1");
        }
    }
}