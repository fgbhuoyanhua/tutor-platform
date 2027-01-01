package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.PageParam;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.entity.AnnouncementReadEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.mapper.AnnouncementReadMapper;
import com.tutor.platform.realtime.RealtimeEventPublisher;
import com.tutor.platform.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * 系统公告实现：新建默认草稿（status=0），发布后公开接口才可见；置顶优先。
 */
@Service
@RequiredArgsConstructor
public class AnnouncementServiceImpl implements AnnouncementService {

    private final AnnouncementMapper announcementMapper;
    private final AnnouncementReadMapper announcementReadMapper;
    private final RealtimeEventPublisher realtimeEventPublisher;

    @Override
    public IPage<AnnouncementEntity> pagePublished(long page, long size, Long uid) {
        LambdaQueryWrapper<AnnouncementEntity> qw = new LambdaQueryWrapper<>();
        qw.eq(AnnouncementEntity::getStatus, 1)
                .orderByDesc(AnnouncementEntity::getPinned)
                .orderByDesc(AnnouncementEntity::getCreateTime)
                .orderByDesc(AnnouncementEntity::getId);
        IPage<AnnouncementEntity> p = announcementMapper.selectPage(
                new Page<>(PageParam.normalizePage(page), PageParam.normalizeSize(size)), qw);
        Set<Long> readIds = uid == null ? new HashSet<>()
                : new HashSet<>(announcementReadMapper.selectReadIds(uid));
        if (p.getRecords() != null) {
            p.getRecords().forEach(a -> a.setIsRead(uid != null && readIds.contains(a.getId())));
        }
        return p;
    }

    @Override
    public AnnouncementEntity detailPublished(Long id, Long uid) {
        AnnouncementEntity a = id == null ? null : announcementMapper.selectById(id);
        if (a == null || a.getStatus() == null || a.getStatus() != 1) {
            throw new BizException(404, "公告不存在");
        }
        boolean read = uid != null && announcementReadMapper.selectCount(
                new LambdaQueryWrapper<AnnouncementReadEntity>()
                        .eq(AnnouncementReadEntity::getAnnouncementId, id)
                        .eq(AnnouncementReadEntity::getUserId, uid)) > 0;
        a.setIsRead(read);
        return a;
    }

    @Override
    public long unreadCount(Long uid) {
        if (uid == null) {
            return 0;
        }
        Long published = announcementMapper.selectCount(new LambdaQueryWrapper<AnnouncementEntity>()
                .eq(AnnouncementEntity::getStatus, 1));
        Long read = announcementReadMapper.selectCount(new LambdaQueryWrapper<AnnouncementReadEntity>()
                .eq(AnnouncementReadEntity::getUserId, uid)
                .inSql(AnnouncementReadEntity::getAnnouncementId,
                        "SELECT id FROM announcement WHERE status = 1"));
        return Math.max(0, (published == null ? 0 : published) - (read == null ? 0 : read));
    }

    @Override
    public void markRead(Long uid, Long announcementId) {
        if (uid == null) {
            throw new BizException(401, "请先登录");
        }
        AnnouncementEntity a = announcementId == null ? null : announcementMapper.selectById(announcementId);
        if (a == null || a.getStatus() == null || a.getStatus() != 1) {
            throw new BizException(404, "公告不存在");
        }
        announcementReadMapper.insertIgnore(announcementId, uid);
    }

    @Override
    public void markAllRead(Long uid) {
        if (uid == null) {
            throw new BizException(401, "请先登录");
        }
        java.util.List<AnnouncementEntity> list = announcementMapper.selectList(
                new LambdaQueryWrapper<AnnouncementEntity>().eq(AnnouncementEntity::getStatus, 1));
        for (AnnouncementEntity a : list) {
            announcementReadMapper.insertIgnore(a.getId(), uid);
        }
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
        // 更新后仍为已发布状态：向在线用户广播公告变更
        if (old.getStatus() != null && old.getStatus() == 1) {
            realtimeEventPublisher.publishAnnouncement(old.getId(), old.getUpdateTime());
        }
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
        // 状态改为已发布时向全部在线用户广播
        if (status == 1) {
            realtimeEventPublisher.publishAnnouncement(id, upd.getUpdateTime());
        }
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