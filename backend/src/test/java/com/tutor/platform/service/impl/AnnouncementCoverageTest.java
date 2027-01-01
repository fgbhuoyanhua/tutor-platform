package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tutor.platform.common.BizException;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.mapper.AnnouncementReadMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnnouncementCoverageTest {

    private AnnouncementMapper mapper;
    private AnnouncementReadMapper readMapper;
    private AnnouncementServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(AnnouncementMapper.class);
        readMapper = mock(AnnouncementReadMapper.class);
        service = new AnnouncementServiceImpl(mapper, readMapper, mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));
    }

    private AnnouncementEntity announcement(Long id, Integer status) {
        AnnouncementEntity a = new AnnouncementEntity();
        a.setId(id);
        a.setStatus(status);
        return a;
    }

    private AnnouncementSaveDTO dto(String title, String content, Integer pinned) {
        AnnouncementSaveDTO d = new AnnouncementSaveDTO();
        d.setTitle(title);
        d.setContent(content);
        d.setPinned(pinned);
        return d;
    }

    @Test
    @DisplayName("pagePublished：未登录不查已读并全部标记未读；登录用户按已读 ID 标记；空记录安全")
    void pagePublishedReadFlags() {
        Page<AnnouncementEntity> page = new Page<>(1, 10, 2);
        AnnouncementEntity a1 = announcement(1L, 1);
        AnnouncementEntity a2 = announcement(2L, 1);
        page.setRecords(List.of(a1, a2));
        when(mapper.selectPage(any(), any())).thenReturn(page);

        IPage<AnnouncementEntity> result = service.pagePublished(0, -5, null);
        assertFalse(a1.getIsRead());
        assertFalse(a2.getIsRead());
        verify(readMapper, never()).selectReadIds(anyLong());

        when(readMapper.selectReadIds(7L)).thenReturn(List.of(1L));
        service.pagePublished(1, 10, 7L);
        assertTrue(a1.getIsRead());
        assertFalse(a2.getIsRead());

        IPage<AnnouncementEntity> nullRecords = mock(IPage.class);
        when(nullRecords.getRecords()).thenReturn(null);
        when(mapper.selectPage(any(), any())).thenReturn(nullRecords);
        when(readMapper.selectReadIds(7L)).thenReturn(List.of());
        service.pagePublished(1, 10, 7L);
        verify(readMapper, times(2)).selectReadIds(7L);
    }

    @Test
    @DisplayName("detailPublished：null ID/不存在/状态 null/非发布均 404；已发布按登录用户查已读")
    void detailPublishedBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.detailPublished(null, 1L)).getCode());
        when(mapper.selectById(1L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.detailPublished(1L, 1L)).getCode());
        AnnouncementEntity noStatus = announcement(2L, null);
        when(mapper.selectById(2L)).thenReturn(noStatus);
        assertEquals(404, assertThrows(BizException.class, () -> service.detailPublished(2L, 1L)).getCode());
        AnnouncementEntity draft = announcement(3L, 0);
        when(mapper.selectById(3L)).thenReturn(draft);
        assertEquals(404, assertThrows(BizException.class, () -> service.detailPublished(3L, 1L)).getCode());

        AnnouncementEntity pub = announcement(4L, 1);
        when(mapper.selectById(4L)).thenReturn(pub);
        assertEquals(4L, service.detailPublished(4L, null).getId());
        assertFalse(pub.getIsRead());

        when(readMapper.selectCount(any())).thenReturn(1L);
        assertTrue(service.detailPublished(4L, 7L).getIsRead());
        when(readMapper.selectCount(any())).thenReturn(0L);
        assertFalse(service.detailPublished(4L, 7L).getIsRead());
    }

    @Test
    @DisplayName("unreadCount：未登录返回 0；已发布/已读为 null 按 0；已读大于已发布不出现负数")
    void unreadCountBranches() {
        assertEquals(0, service.unreadCount(null));
        verify(mapper, never()).selectCount(any());

        when(mapper.selectCount(any())).thenReturn(null);
        when(readMapper.selectCount(any())).thenReturn(null);
        assertEquals(0, service.unreadCount(7L));

        when(mapper.selectCount(any())).thenReturn(3L);
        when(readMapper.selectCount(any())).thenReturn(5L);
        assertEquals(0, service.unreadCount(7L));
    }

    @Test
    @DisplayName("markRead：未登录 401，公告 null/不存在/状态 null/草稿 404，已发布幂等写入")
    void markReadBranches() {
        assertEquals(401, assertThrows(BizException.class, () -> service.markRead(null, 1L)).getCode());
        assertEquals(404, assertThrows(BizException.class, () -> service.markRead(7L, null)).getCode());
        when(mapper.selectById(1L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.markRead(7L, 1L)).getCode());
        when(mapper.selectById(2L)).thenReturn(announcement(2L, null));
        assertEquals(404, assertThrows(BizException.class, () -> service.markRead(7L, 2L)).getCode());
        when(mapper.selectById(3L)).thenReturn(announcement(3L, 0));
        assertEquals(404, assertThrows(BizException.class, () -> service.markRead(7L, 3L)).getCode());
        verify(readMapper, never()).insertIgnore(anyLong(), anyLong());

        when(mapper.selectById(4L)).thenReturn(announcement(4L, 1));
        service.markRead(7L, 4L);
        verify(readMapper).insertIgnore(4L, 7L);
    }

    @Test
    @DisplayName("markAllRead：未登录 401；空列表不写；逐条写入已发布公告")
    void markAllReadBranches() {
        assertEquals(401, assertThrows(BizException.class, () -> service.markAllRead(null)).getCode());
        when(mapper.selectList(any())).thenReturn(List.of());
        service.markAllRead(7L);
        verify(readMapper, never()).insertIgnore(anyLong(), anyLong());

        when(mapper.selectList(any())).thenReturn(List.of(announcement(1L, 1), announcement(2L, 1)));
        service.markAllRead(7L);
        verify(readMapper).insertIgnore(1L, 7L);
        verify(readMapper).insertIgnore(2L, 7L);
    }

    @Test
    @DisplayName("adminPage：拒绝非法状态，null/0/1 状态均可分页")
    void adminPageBranches() {
        assertEquals(400, assertThrows(BizException.class, () -> service.adminPage(2, 1, 10)).getCode());
        Page<AnnouncementEntity> page = new Page<>(1, 10, 0);
        when(mapper.selectPage(any(), any())).thenReturn(page);
        service.adminPage(null, 1, 10);
        service.adminPage(0, 0, 0);
        service.adminPage(1, 1, 10);
        verify(mapper, times(3)).selectPage(any(), any());
    }

    @Test
    @DisplayName("create/update 校验：null DTO、空内容、标题超长、内容超长、置顶非法均 400")
    void validateBranches() {
        assertEquals("公告标题不能为空", assertThrows(BizException.class, () -> service.create(1L, null)).getMessage());
        assertEquals("公告内容不能为空", assertThrows(BizException.class, () -> service.create(1L, dto("标题", "  ", 0))).getMessage());
        assertEquals("公告标题不能超过100字", assertThrows(BizException.class, () -> service.create(1L, dto("字".repeat(101), "内容", 0))).getMessage());
        assertEquals("公告内容不能超过2000字", assertThrows(BizException.class, () -> service.create(1L, dto("标题", "字".repeat(2001), 0))).getMessage());
        assertEquals("置顶标记只能为 0 或 1", assertThrows(BizException.class, () -> service.create(1L, dto("标题", "内容", -1))).getMessage());
        AnnouncementEntity[] saved = new AnnouncementEntity[1];
        when(mapper.insert(any(AnnouncementEntity.class))).thenAnswer(inv -> {
            AnnouncementEntity a = inv.getArgument(0);
            saved[0] = a;
            a.setId(5L);
            return 1;
        });
        assertEquals(5L, service.create(1L, dto("标题", "内容", 1)));
        assertEquals(1, saved[0].getPinned());
        assertEquals(0, saved[0].getStatus());
    }

    @Test
    @DisplayName("update：ID null/不存在 404；成功更新标题/内容/置顶默认 0/更新时间")
    void updateBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.update(null, dto("标题", "内容", 0))).getCode());
        when(mapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.update(9L, dto("标题", "内容", 0))).getCode());

        AnnouncementEntity old = announcement(5L, 1);
        when(mapper.selectById(5L)).thenReturn(old);
        assertEquals(400, assertThrows(BizException.class, () -> service.update(5L, dto("标题", "", 0))).getCode());
        service.update(5L, dto(" 新标题 ", " 新内容 ", null));
        assertEquals("新标题", old.getTitle());
        assertEquals("新内容", old.getContent());
        assertEquals(0, old.getPinned());
        assertNotNull(old.getUpdateTime());
        verify(mapper).updateById(old);
    }

    @Test
    @DisplayName("changeStatus：null/非法状态 400；id null/不存在 404；成功只更新状态与时间")
    void changeStatusFullBranches() {
        assertEquals(400, assertThrows(BizException.class, () -> service.changeStatus(1L, null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.changeStatus(1L, 2)).getCode());
        assertEquals(404, assertThrows(BizException.class, () -> service.changeStatus(null, 1)).getCode());
        when(mapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.changeStatus(9L, 0)).getCode());

        when(mapper.selectById(5L)).thenReturn(announcement(5L, 0));
        service.changeStatus(5L, 1);
        org.mockito.ArgumentCaptor<AnnouncementEntity> captor = org.mockito.ArgumentCaptor.forClass(AnnouncementEntity.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(5L, captor.getValue().getId());
        assertEquals(1, captor.getValue().getStatus());
        assertNotNull(captor.getValue().getUpdateTime());
        assertNull(captor.getValue().getTitle());
    }

    @Test
    @DisplayName("delete：null ID/不存在 404；存在则删除")
    void deleteFullBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.delete(null)).getCode());
        when(mapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.delete(9L)).getCode());
        when(mapper.selectById(5L)).thenReturn(announcement(5L, 1));
        service.delete(5L);
        verify(mapper).deleteById(5L);
    }
}