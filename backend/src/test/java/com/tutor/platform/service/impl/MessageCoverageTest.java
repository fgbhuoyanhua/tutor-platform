package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.MessageMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.vo.ConversationVO;
import com.tutor.platform.vo.PeerProfileVO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MessageCoverageTest {

    private MessageMapper messageMapper;
    private UserMapper userMapper;
    private TutorMapper tutorMapper;
    private SubjectMapper subjectMapper;
    private MessageServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), ""),
                MessageEntity.class);
    }

    @BeforeEach
    void setUp() {
        messageMapper = mock(MessageMapper.class);
        userMapper = mock(UserMapper.class);
        tutorMapper = mock(TutorMapper.class);
        subjectMapper = mock(SubjectMapper.class);
        service = new MessageServiceImpl(messageMapper, userMapper, tutorMapper, subjectMapper,
                mock(com.tutor.platform.realtime.RealtimeEventPublisher.class));
    }

    private MessageEntity msg(Long id, Long fromId, Long toId, Integer type, String content) {
        MessageEntity m = new MessageEntity();
        m.setId(id);
        m.setFromId(fromId);
        m.setToId(toId);
        m.setType(type);
        m.setContent(content);
        return m;
    }

    private MessageEntity msg(Long id, Long fromId, Long toId, Integer type, String content,
                              Integer isRead, Integer recalled, LocalDateTime createTime) {
        MessageEntity m = msg(id, fromId, toId, type, content);
        m.setIsRead(isRead);
        m.setRecalled(recalled);
        m.setCreateTime(createTime);
        return m;
    }

    private UserEntity user(Long id, Integer role, String realName, String avatar, String region) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setRole(role);
        u.setRealName(realName);
        u.setAvatar(avatar);
        u.setRegion(region);
        return u;
    }

    @Test
    @DisplayName("send：初始化未读/未撤回/未删除字段，超过500字截断，空内容/边界500不截断")
    void sendInitializesAndTruncates() {
        ArgumentCaptor<MessageEntity> captor = ArgumentCaptor.forClass(MessageEntity.class);
        service.send(1L, 2L, 4, "x".repeat(501));
        verify(messageMapper).insert(captor.capture());
        MessageEntity m = captor.getValue();
        assertEquals(1L, m.getFromId());
        assertEquals(2L, m.getToId());
        assertEquals(4, m.getType());
        assertEquals(500, m.getContent().length());
        assertEquals(0, m.getIsRead());
        assertEquals(0, m.getRecalled());
        assertEquals(0, m.getDeletedFrom());
        assertEquals(0, m.getDeletedTo());
        assertNotNull(m.getCreateTime());

        MessageEntity exact = new MessageEntity();
        when(messageMapper.insert(any(MessageEntity.class))).thenAnswer(inv -> {
            MessageEntity arg = inv.getArgument(0);
            exact.setContent(arg.getContent());
            return 1;
        });
        service.send(1L, 2L, 1, "y".repeat(500));
        assertEquals(500, exact.getContent().length());

        service.send(1L, 2L, 2, null);
        ArgumentCaptor<MessageEntity> captor2 = ArgumentCaptor.forClass(MessageEntity.class);
        verify(messageMapper, org.mockito.Mockito.times(3)).insert(captor2.capture());
        assertNull(captor2.getAllValues().get(2).getContent());
    }

    @Test
    @DisplayName("conversation：保留倒序查询后反转为升序，已撤回内容替换，进入对话标记对方私信已读")
    void conversationReversesAndMasksRecalled() {
        MessageEntity recent = msg(2L, 2L, 1L, 4, "最近", 0, 0, LocalDateTime.now());
        MessageEntity old = msg(1L, 1L, 2L, 4, "较早", 1, 0, LocalDateTime.now().minusMinutes(5));
        MessageEntity recalled = msg(3L, 1L, 2L, 4, "秘密", 0, 1, LocalDateTime.now().minusMinutes(10));
        recalled.setRecalled(1);
        List<MessageEntity> fromDb = new ArrayList<>(List.of(recent, old, recalled));
        when(messageMapper.selectList(any())).thenReturn(fromDb);

        List<MessageEntity> result = service.conversation(1L, 2L);

        assertEquals(3, result.size());
        assertEquals(3L, result.get(0).getId());
        assertEquals("消息已撤回", result.get(0).getContent());
        assertEquals("较早", result.get(1).getContent());
        assertEquals("最近", result.get(2).getContent());
        ArgumentCaptor<MessageEntity> upd = ArgumentCaptor.forClass(MessageEntity.class);
        verify(messageMapper).update(upd.capture(), any());
        assertEquals(1, upd.getValue().getIsRead());
    }

    @Test
    @DisplayName("conversations：空列表不查用户；按对方聚合、未读统计、撤回文案、最后时间取最新、缺失用户/空名回退")
    void conversationsAggregationBranches() {
        when(messageMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.conversations(1L).isEmpty());
        verifyNoInteractions(userMapper);

        LocalDateTime t1 = LocalDateTime.of(2026, 12, 1, 10, 0);
        LocalDateTime t2 = t1.plusMinutes(5);
        LocalDateTime t3 = t1.plusMinutes(10);
        MessageEntity m1 = msg(1L, 1L, 2L, 4, "hello", 1, 0, t2);
        MessageEntity m2 = msg(2L, 2L, 1L, 4, "older", 0, 0, t1);
        MessageEntity m3 = msg(3L, 2L, 1L, 4, "hidden", 0, 1, t2);
        MessageEntity m4 = msg(4L, 2L, 1L, 4, "nullRead", null, 0, t1);
        MessageEntity m5 = msg(5L, 3L, 1L, 4, "from3", 0, 1, t3);
        MessageEntity m6 = msg(6L, 1L, 4L, 4, "to4", 1, 0, t3);
        when(messageMapper.selectList(any())).thenReturn(List.of(m1, m2, m3, m4, m5, m6));

        UserEntity user2 = user(2L, 2, "王老师", "a.png", null);
        UserEntity dupUser2 = user(2L, 2, "重复", "dup.png", null);
        UserEntity user4 = user(4L, 1, null, "b.png", null);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user2, dupUser2, user4));

        List<ConversationVO> list = service.conversations(1L);
        assertEquals(3, list.size());

        ConversationVO cv2 = list.get(0);
        assertEquals(2L, cv2.getOtherId());
        assertEquals("王老师", cv2.getOtherName());
        assertEquals("a.png", cv2.getOtherAvatar());
        assertEquals("hello", cv2.getLastContent());
        assertEquals(t2, cv2.getLastTime());
        assertEquals(2, cv2.getUnread());

        ConversationVO cv3 = list.get(1);
        assertEquals(3L, cv3.getOtherId());
        assertEquals("用户3", cv3.getOtherName());
        assertNull(cv3.getOtherAvatar());
        assertEquals("消息已撤回", cv3.getLastContent());
        assertEquals(1, cv3.getUnread());

        ConversationVO cv4 = list.get(2);
        assertEquals(4L, cv4.getOtherId());
        assertEquals("用户4", cv4.getOtherName());
        assertEquals("b.png", cv4.getOtherAvatar());
        assertEquals("to4", cv4.getLastContent());
        assertEquals(0, cv4.getUnread());
    }

    @Test
    @DisplayName("peerProfile：参数校验、角色文案、姓名回退、普通用户直接返回")
    void peerProfileValidationAndNonTutorRoles() {
        assertEquals(400, assertThrows(BizException.class, () -> service.peerProfile(1L, null)).getCode());
        when(userMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.peerProfile(1L, 9L)).getCode());

        when(userMapper.selectById(5L)).thenReturn(user(5L, null, null, "a.png", "上海"));
        PeerProfileVO noRole = service.peerProfile(1L, 5L);
        assertEquals(0, noRole.getRole());
        assertEquals("用户", noRole.getRoleLabel());
        assertEquals("用户5", noRole.getName());
        assertEquals("a.png", noRole.getAvatar());
        assertEquals("上海", noRole.getRegion());

        when(userMapper.selectById(6L)).thenReturn(user(6L, 1, "  ", null, "北京"));
        PeerProfileVO student = service.peerProfile(1L, 6L);
        assertEquals("学生", student.getRoleLabel());
        assertEquals("用户6", student.getName());

        when(userMapper.selectById(7L)).thenReturn(user(7L, 3, "管理员", null, null));
        assertEquals("管理员", service.peerProfile(1L, 7L).getRoleLabel());
        when(userMapper.selectById(8L)).thenReturn(user(8L, 9, "陌生人", null, null));
        PeerProfileVO unknown = service.peerProfile(1L, 8L);
        assertEquals("用户", unknown.getRoleLabel());
        assertEquals("陌生人", unknown.getName());
        verifyNoInteractions(tutorMapper);
    }

    @Test
    @DisplayName("peerProfile：老师角色无档案保留基础资料；有档案补科目/城市/认证字段并覆盖各种空值分支")
    void peerProfileTutorBranches() {
        when(userMapper.selectById(100L)).thenReturn(user(100L, 2, null, "t.png", null));
        when(tutorMapper.selectOne(any())).thenReturn(null);
        PeerProfileVO noTutor = service.peerProfile(1L, 100L);
        assertEquals("老师", noTutor.getRoleLabel());
        assertEquals("用户100", noTutor.getName());
        assertNull(noTutor.getTutorId());

        TutorEntity teacher = new TutorEntity();
        teacher.setId(20L);
        teacher.setUserId(101L);
        teacher.setSubjectId(null);
        teacher.setCertStatus(null);
        teacher.setCity(" 苏州 ");
        teacher.setGrade("高二");
        teacher.setPrice(new BigDecimal("150"));
        teacher.setRating(new BigDecimal("4.9"));
        teacher.setSchool("隐藏学校");
        teacher.setMajor("隐藏专业");
        teacher.setGradeLevel("隐藏学历");
        teacher.setIntroduce("耐心负责");
        when(userMapper.selectById(101L)).thenReturn(user(101L, 2, "李老师", "t2.png", null));
        when(tutorMapper.selectOne(any())).thenReturn(teacher);
        PeerProfileVO uncertified = service.peerProfile(1L, 101L);
        assertEquals(20L, uncertified.getTutorId());
        assertEquals(" 苏州 ", uncertified.getRegion());
        assertNull(uncertified.getSubjectName());
        assertEquals("高二", uncertified.getGrade());
        assertEquals(new BigDecimal("150"), uncertified.getPrice());
        assertEquals(new BigDecimal("4.9"), uncertified.getRating());
        assertEquals("耐心负责", uncertified.getIntroduce());
        assertNull(uncertified.getSchool());
        assertNull(uncertified.getMajor());
        assertNull(uncertified.getGradeLevel());
        assertNull(uncertified.getCertStatus());

        TutorEntity certified = new TutorEntity();
        certified.setId(21L);
        certified.setUserId(102L);
        certified.setSubjectId(9L);
        certified.setCertStatus(2);
        certified.setCity("苏州");
        certified.setSchool("南京大学");
        certified.setMajor("数学");
        certified.setGradeLevel("本科");
        certified.setGrade("高三");
        certified.setIntroduce("经验丰富");
        SubjectEntity subject = new SubjectEntity();
        subject.setId(9L);
        subject.setName("数学");
        when(userMapper.selectById(102L)).thenReturn(user(102L, 2, "王老师", "t3.png", "南京"));
        when(tutorMapper.selectOne(any())).thenReturn(certified);
        when(subjectMapper.selectById(9L)).thenReturn(subject);
        PeerProfileVO full = service.peerProfile(1L, 102L);
        assertEquals("南京", full.getRegion(), "已有地区不覆盖为城市");
        assertEquals("数学", full.getSubjectName());
        assertEquals("南京大学", full.getSchool());
        assertEquals("数学", full.getMajor());
        assertEquals("本科", full.getGradeLevel());
        assertEquals(2, full.getCertStatus());

        TutorEntity blankRegion = new TutorEntity();
        blankRegion.setId(22L);
        blankRegion.setUserId(103L);
        blankRegion.setSubjectId(9L);
        blankRegion.setCertStatus(1);
        blankRegion.setCity("   ");
        blankRegion.setSchool("不返回");
        when(userMapper.selectById(103L)).thenReturn(user(103L, 2, "赵老师", null, " "));
        when(tutorMapper.selectOne(any())).thenReturn(blankRegion);
        when(subjectMapper.selectById(9L)).thenReturn(null);
        PeerProfileVO missingSubject = service.peerProfile(1L, 103L);
        assertEquals(" ", missingSubject.getRegion());
        assertNull(missingSubject.getSubjectName());
        assertNull(missingSubject.getSchool());
    }

    @Test
    @DisplayName("listByUser/fillRelatedOrderNo：空结果安全；跳过 null/type null/私信/无内容，解析多种订单号写法")
    void listByUserAndRelatedOrderNoParsing() {
        when(messageMapper.selectList(any())).thenReturn(null);
        assertNull(service.listByUser(1L));
        when(messageMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.listByUser(1L).isEmpty());

        MessageEntity nullType = msg(1L, 3L, 1L, null, "订单：ABC12345");
        MessageEntity privateMsg = msg(2L, 3L, 1L, 4, "订单：ABC12345");
        MessageEntity nullContent = msg(3L, 3L, 1L, 1, null);
        MessageEntity noOrder = msg(4L, 3L, 1L, 1, "普通通知内容");
        MessageEntity fullColon = msg(5L, 3L, 1L, 2, "订单号：20261220102047160406，已确认");
        MessageEntity shortNo = msg(6L, 3L, 1L, 3, "（订单 ABCDEF12）请关注");
        when(messageMapper.selectList(any())).thenReturn(
                Arrays.asList(null, nullType, privateMsg, nullContent, noOrder, fullColon, shortNo));

        List<MessageEntity> list = service.listByUser(1L);
        assertEquals(7, list.size());
        assertNull(nullType.getRelatedOrderNo());
        assertNull(privateMsg.getRelatedOrderNo());
        assertNull(nullContent.getRelatedOrderNo());
        assertNull(noOrder.getRelatedOrderNo());
        assertEquals("20261220102047160406", fullColon.getRelatedOrderNo());
        assertEquals("ABCDEF12", shortNo.getRelatedOrderNo());
    }

    @Test
    @DisplayName("unreadCount/unreadCounts：空列表全为 0；统计私信与通知（type null 计入通知），total 为二者之和")
    void unreadCountsBranches() {
        when(messageMapper.selectList(any())).thenReturn(List.of());
        Map<String, Integer> zero = service.unreadCounts(1L);
        assertEquals(0, zero.get("noticeUnread"));
        assertEquals(0, zero.get("privateUnread"));
        assertEquals(0, zero.get("total"));
        assertEquals(0, service.unreadCount(1L));

        MessageEntity p1 = msg(1L, 2L, 1L, 4, "p1");
        MessageEntity p2 = msg(2L, 2L, 1L, 4, "p2");
        MessageEntity n1 = msg(3L, 2L, 1L, 1, "n1");
        MessageEntity n2 = msg(4L, 2L, 1L, null, "n2");
        when(messageMapper.selectList(any())).thenReturn(List.of(p1, p2, n1, n2));
        Map<String, Integer> counts = service.unreadCounts(1L);
        assertEquals(2, counts.get("noticeUnread"));
        assertEquals(2, counts.get("privateUnread"));
        assertEquals(4, counts.get("total"));
        assertEquals(4, service.unreadCount(1L));
    }

    @Test
    @DisplayName("markRead/deleteRead/markOneRead：分别写入 isRead=1 与 deletedTo=1 的更新实体")
    void markAndDeleteUpdateEntities() {
        ArgumentCaptor<MessageEntity> captor = ArgumentCaptor.forClass(MessageEntity.class);
        service.markRead(1L);
        verify(messageMapper).update(captor.capture(), any());
        assertEquals(1, captor.getValue().getIsRead());

        ArgumentCaptor<MessageEntity> delCaptor = ArgumentCaptor.forClass(MessageEntity.class);
        service.deleteRead(1L);
        verify(messageMapper, org.mockito.Mockito.times(2)).update(delCaptor.capture(), any());
        assertEquals(1, delCaptor.getValue().getDeletedTo());

        ArgumentCaptor<MessageEntity> oneCaptor = ArgumentCaptor.forClass(MessageEntity.class);
        service.markOneRead(1L, 88L);
        verify(messageMapper, org.mockito.Mockito.times(3)).update(oneCaptor.capture(), any());
        assertEquals(1, oneCaptor.getValue().getIsRead());
    }

    @Test
    @DisplayName("recall：404/403/非私信/已撤回幂等/超2分钟/成功更新撤回字段/null时间与未撤回可撤回")
    void recallAllBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.recall(1L, null)).getCode());
        when(messageMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.recall(1L, 9L)).getCode());

        MessageEntity others = msg(1L, 2L, 3L, 4, "x");
        when(messageMapper.selectById(1L)).thenReturn(others);
        assertEquals(403, assertThrows(BizException.class, () -> service.recall(1L, 1L)).getCode());

        MessageEntity notice = msg(2L, 1L, 3L, 1, "x");
        when(messageMapper.selectById(2L)).thenReturn(notice);
        assertEquals(400, assertThrows(BizException.class, () -> service.recall(1L, 2L)).getCode());
        MessageEntity nullType = msg(3L, 1L, 3L, null, "x");
        when(messageMapper.selectById(3L)).thenReturn(nullType);
        assertEquals(400, assertThrows(BizException.class, () -> service.recall(1L, 3L)).getCode());

        MessageEntity already = msg(4L, 1L, 3L, 4, "x");
        already.setRecalled(1);
        when(messageMapper.selectById(4L)).thenReturn(already);
        service.recall(1L, 4L);
        verify(messageMapper, never()).updateById(any(MessageEntity.class));

        MessageEntity old = msg(5L, 1L, 3L, 4, "x", 0, 0, LocalDateTime.now().minusMinutes(3));
        when(messageMapper.selectById(5L)).thenReturn(old);
        assertEquals(400, assertThrows(BizException.class, () -> service.recall(1L, 5L)).getCode());

        MessageEntity nullTime = msg(6L, 1L, 3L, 4, "x", 0, null, null);
        when(messageMapper.selectById(6L)).thenReturn(nullTime);
        service.recall(1L, 6L);
        ArgumentCaptor<MessageEntity> upd = ArgumentCaptor.forClass(MessageEntity.class);
        verify(messageMapper).updateById(upd.capture());
        assertEquals(6L, upd.getValue().getId());
        assertEquals(1, upd.getValue().getRecalled());
        assertNotNull(upd.getValue().getRecalledTime());
    }

    @Test
    @DisplayName("deleteMessage：null/不存在 404，非双方 403，发送方/接收方/双方分别设置对应删除标记")
    void deleteMessageAllBranches() {
        assertEquals(404, assertThrows(BizException.class, () -> service.deleteMessage(1L, null)).getCode());
        when(messageMapper.selectById(9L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.deleteMessage(1L, 9L)).getCode());

        MessageEntity unrelated = msg(1L, 2L, 3L, 4, "x");
        when(messageMapper.selectById(1L)).thenReturn(unrelated);
        assertEquals(403, assertThrows(BizException.class, () -> service.deleteMessage(1L, 1L)).getCode());

        MessageEntity fromOnly = msg(2L, 1L, 3L, 4, "x");
        when(messageMapper.selectById(2L)).thenReturn(fromOnly);
        service.deleteMessage(1L, 2L);

        MessageEntity toOnly = msg(3L, 2L, 1L, 4, "x");
        when(messageMapper.selectById(3L)).thenReturn(toOnly);
        service.deleteMessage(1L, 3L);

        MessageEntity self = msg(4L, 1L, 1L, 4, "x");
        when(messageMapper.selectById(4L)).thenReturn(self);
        service.deleteMessage(1L, 4L);

        ArgumentCaptor<LambdaUpdateWrapper<MessageEntity>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(messageMapper, org.mockito.Mockito.times(3)).update(isNull(), captor.capture());
        assertEquals(3, captor.getAllValues().size());
        assertNotNull(captor.getAllValues().get(0));
        verify(messageMapper, never()).update(any(MessageEntity.class), any());
    }
}