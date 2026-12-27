package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.entity.FavoriteEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.mapper.FavoriteMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.service.TutorService;
import com.tutor.platform.vo.TutorVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 收藏服务单元测试：上架校验、幂等重复收藏、取消收藏、我的收藏按 ID 回查。
 * 补齐旧交接单里 FavoriteServiceImpl 缺少专门测试类的缺口。
 */
class FavoriteServiceImplTest {

    private FavoriteMapper favoriteMapper;
    private TutorMapper tutorMapper;
    private TutorService tutorService;
    private FavoriteServiceImpl service;

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                FavoriteEntity.class);
    }

    @BeforeEach
    void setUp() {
        favoriteMapper = mock(FavoriteMapper.class);
        tutorMapper = mock(TutorMapper.class);
        tutorService = mock(TutorService.class);
        service = new FavoriteServiceImpl(favoriteMapper, tutorMapper, tutorService);
    }

    private TutorEntity tutor(Long id, Integer status) {
        TutorEntity t = new TutorEntity();
        t.setId(id);
        t.setStatus(status);
        return t;
    }

    @Test
    @DisplayName("收藏：老师不存在 → 400")
    void addRejectsMissingTutor() {
        when(tutorMapper.selectById(99L)).thenReturn(null);
        BizException e = assertThrows(BizException.class, () -> service.add(10L, 99L));
        assertEquals(400, e.getCode());
        assertEquals("老师不存在或未上架", e.getMessage());
        verify(favoriteMapper, never()).insert(any(FavoriteEntity.class));
    }

    @Test
    @DisplayName("收藏：老师未上架 → 400")
    void addRejectsOfflineTutor() {
        when(tutorMapper.selectById(2L)).thenReturn(tutor(2L, 0));
        BizException e = assertThrows(BizException.class, () -> service.add(10L, 2L));
        assertEquals(400, e.getCode());
        assertEquals("老师不存在或未上架", e.getMessage());
        verify(favoriteMapper, never()).insert(any(FavoriteEntity.class));
    }

    @Test
    @DisplayName("收藏：老师状态为 null（脏数据）→ 按未上架返回 400，不抛 NPE")
    void addRejectsTutorWithNullStatus() {
        when(tutorMapper.selectById(2L)).thenReturn(tutor(2L, null));
        BizException e = assertThrows(BizException.class, () -> service.add(10L, 2L));
        assertEquals(400, e.getCode());
        assertEquals("老师不存在或未上架", e.getMessage());
        verify(favoriteMapper, never()).insert(any(FavoriteEntity.class));
    }

    @Test
    @DisplayName("收藏：成功写入学生、老师与收藏时间")
    void addSuccess() {
        when(tutorMapper.selectById(2L)).thenReturn(tutor(2L, 1));

        service.add(10L, 2L);

        ArgumentCaptor<FavoriteEntity> captor = ArgumentCaptor.forClass(FavoriteEntity.class);
        verify(favoriteMapper).insert(captor.capture());
        FavoriteEntity saved = captor.getValue();
        assertEquals(10L, saved.getStudentId());
        assertEquals(2L, saved.getTutorId());
        assertNotNull(saved.getCreateTime());
    }

    @Test
    @DisplayName("收藏：重复收藏被唯一索引拦截时保持幂等，不向外抛异常")
    void addDuplicateIsIdempotent() {
        when(tutorMapper.selectById(2L)).thenReturn(tutor(2L, 1));
        doThrow(new DuplicateKeyException("Duplicate entry '10-2' for key 'uk_student_tutor'"))
                .when(favoriteMapper).insert(any(FavoriteEntity.class));

        service.add(10L, 2L);

        verify(favoriteMapper).insert(any(FavoriteEntity.class));
    }

    @Test
    @DisplayName("取消收藏：按学生与老师执行删除")
    void removeDeletesByStudentAndTutor() {
        service.remove(10L, 2L);
        verify(favoriteMapper).delete(any());
    }

    @Test
    @DisplayName("我的收藏：按收藏记录的老师 ID 回查并返回 VO 列表")
    void myFavoritesReturnsTutorVOs() {
        FavoriteEntity a = new FavoriteEntity();
        a.setStudentId(10L);
        a.setTutorId(602L);
        a.setCreateTime(LocalDateTime.of(2026, 12, 20, 10, 0));
        FavoriteEntity b = new FavoriteEntity();
        b.setStudentId(10L);
        b.setTutorId(603L);
        b.setCreateTime(LocalDateTime.of(2026, 12, 19, 10, 0));
        when(favoriteMapper.selectList(any())).thenReturn(List.of(a, b));
        TutorVO vo1 = TutorVO.builder().id(602L).build();
        TutorVO vo2 = TutorVO.builder().id(603L).build();
        when(tutorService.listByIds(List.of(602L, 603L))).thenReturn(List.of(vo1, vo2));

        List<TutorVO> result = service.myFavorites(10L);

        assertEquals(2, result.size());
        assertEquals(602L, result.get(0).getId());
        assertEquals(603L, result.get(1).getId());
        verify(tutorService).listByIds(List.of(602L, 603L));
    }

    @Test
    @DisplayName("我的收藏：没有收藏记录时回查空列表，不报错")
    void myFavoritesEmpty() {
        when(favoriteMapper.selectList(any())).thenReturn(List.of());
        when(tutorService.listByIds(List.of())).thenReturn(List.of());

        List<TutorVO> result = service.myFavorites(10L);

        assertTrue(result.isEmpty());
    }
}