package com.tutor.platform.service.impl;

import com.tutor.platform.dto.AnnouncementSaveDTO;
import com.tutor.platform.entity.AnnouncementEntity;
import com.tutor.platform.mapper.AnnouncementMapper;
import com.tutor.platform.mapper.AnnouncementReadMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnnouncementGapTest {

    private AnnouncementSaveDTO dto(Integer pinned) {
        AnnouncementSaveDTO d = new AnnouncementSaveDTO();
        d.setTitle(" 公告标题 ");
        d.setContent(" 公告内容 ");
        d.setPinned(pinned);
        return d;
    }

    @Test
    @DisplayName("update：置顶为非空 1 时写入 1；create pinned 为 null 默认 0")
    void updatePinnedNonNullAndCreatePinnedNull() {
        AnnouncementMapper mapper = mock(AnnouncementMapper.class);
        AnnouncementServiceImpl service = new AnnouncementServiceImpl(mapper, mock(AnnouncementReadMapper.class),
                mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));

        AnnouncementEntity old = new AnnouncementEntity();
        old.setId(5L);
        old.setPinned(0);
        when(mapper.selectById(5L)).thenReturn(old);

        service.update(5L, dto(1));
        assertEquals(1, old.getPinned());
        assertEquals("公告标题", old.getTitle());
        assertNotNull(old.getUpdateTime());
        verify(mapper).updateById(old);

        when(mapper.insert(any(AnnouncementEntity.class))).thenAnswer(inv -> {
            ((AnnouncementEntity) inv.getArgument(0)).setId(8L);
            return 1;
        });
        service.create(1L, dto(null));
        ArgumentCaptor<AnnouncementEntity> captor = ArgumentCaptor.forClass(AnnouncementEntity.class);
        verify(mapper).insert(captor.capture());
        assertEquals(0, captor.getValue().getPinned());
        assertEquals("公告标题", captor.getValue().getTitle());
    }

    @Test
    @DisplayName("create：显式传入 pinned=0 通过置顶校验并保存 0")
    void createPinnedZeroAccepted() {
        AnnouncementMapper mapper = mock(AnnouncementMapper.class);
        AnnouncementServiceImpl service = new AnnouncementServiceImpl(mapper, mock(AnnouncementReadMapper.class),
                mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));
        when(mapper.insert(any(AnnouncementEntity.class))).thenAnswer(inv -> {
            ((AnnouncementEntity) inv.getArgument(0)).setId(9L);
            return 1;
        });

        service.create(1L, dto(0));

        ArgumentCaptor<AnnouncementEntity> captor = ArgumentCaptor.forClass(AnnouncementEntity.class);
        verify(mapper).insert(captor.capture());
        assertEquals(0, captor.getValue().getPinned());
        assertEquals(1L, captor.getValue().getCreateBy());
    }
}