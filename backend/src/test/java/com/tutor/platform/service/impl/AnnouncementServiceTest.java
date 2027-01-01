package com.tutor.platform.service.impl;

import com.tutor.platform.common.BizException;
import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.mapper.AnnouncementReadMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 系统公告单测：新建默认草稿、字段校验、草稿不可公开访问、状态与删除。
 */
class AnnouncementServiceTest {

    private AnnouncementMapper mapper;
    private AnnouncementReadMapper readMapper;
    private AnnouncementServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(AnnouncementMapper.class);
        readMapper = mock(AnnouncementReadMapper.class);
        service = new AnnouncementServiceImpl(mapper, readMapper, mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));
    }

    private AnnouncementSaveDTO dto(String title, String content, Integer pinned) {
        AnnouncementSaveDTO d = new AnnouncementSaveDTO();
        d.setTitle(title);
        d.setContent(content);
        d.setPinned(pinned);
        return d;
    }

    @Test
    @DisplayName("新增公告默认草稿：status=0，置顶默认 0，标题内容去首尾空格")
    void createDefaultsToDraft() {
        when(mapper.insert(any(AnnouncementEntity.class))).thenAnswer(inv -> {
            AnnouncementEntity a = inv.getArgument(0);
            a.setId(88L);
            assertEquals(0, a.getStatus());
            assertEquals(0, a.getPinned());
            assertEquals("系统维护通知", a.getTitle());
            assertEquals("内容", a.getContent());
            assertEquals(3L, a.getCreateBy());
            return 1;
        });
        assertEquals(88L, service.create(3L, dto("  系统维护通知  ", " 内容 ", null)));
    }

    @Test
    @DisplayName("标题为空、超长、内容超长、置顶非法均返回 400")
    void validateFields() {
        assertEquals(400, assertThrows(BizException.class,
                () -> service.create(1L, dto("   ", "内容", 0))).getCode());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.create(1L, dto("a".repeat(101), "内容", 0))).getCode());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.create(1L, dto("标题", "x".repeat(2001), 0))).getCode());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.create(1L, dto("标题", "内容", 2))).getCode());
        verify(mapper, never()).insert(any(AnnouncementEntity.class));
    }

    @Test
    @DisplayName("公开详情：草稿按 404 公告不存在")
    void detailDraftIs404() {
        AnnouncementEntity draft = new AnnouncementEntity();
        draft.setId(1L);
        draft.setStatus(0);
        when(mapper.selectById(1L)).thenReturn(draft);
        BizException e = assertThrows(BizException.class, () -> service.detailPublished(1L, null));
        assertEquals(404, e.getCode());
        assertEquals("公告不存在", e.getMessage());
    }

    @Test
    @DisplayName("公开详情：已发布正常返回")
    void detailPublishedOk() {
        AnnouncementEntity pub = new AnnouncementEntity();
        pub.setId(2L);
        pub.setStatus(1);
        when(mapper.selectById(2L)).thenReturn(pub);
        assertEquals(2L, service.detailPublished(2L, null).getId());
    }

    @Test
    @DisplayName("未读数 = 已发布总数 - 当前用户已读数；标记已读写 announcement_read")
    void unreadAndMarkRead() {
        when(mapper.selectCount(any())).thenReturn(3L);
        when(readMapper.selectCount(any())).thenReturn(1L);
        assertEquals(2L, service.unreadCount(7L));
        AnnouncementEntity pub = new AnnouncementEntity();
        pub.setId(2L);
        pub.setStatus(1);
        when(mapper.selectById(2L)).thenReturn(pub);
        service.markRead(7L, 2L);
        verify(readMapper).insertIgnore(2L, 7L);
    }

    @Test
    @DisplayName("状态变更：非法 status 400，公告不存在 404")
    void changeStatusValidation() {
        assertEquals(400, assertThrows(BizException.class,
                () -> service.changeStatus(1L, 2)).getCode());
        when(mapper.selectById(99L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class,
                () -> service.changeStatus(99L, 1)).getCode());
    }

    @Test
    @DisplayName("删除公告：不存在返回 404")
    void deleteMissing404() {
        when(mapper.selectById(99L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.delete(99L)).getCode());
    }
}