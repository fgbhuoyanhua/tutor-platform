package com.tutor.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tutor.platform.common.BizException;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.entity.SubjectEntity;
import com.tutor.platform.entity.TutorEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.MessageMapper;
import com.tutor.platform.mapper.SubjectMapper;
import com.tutor.platform.mapper.TutorMapper;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.realtime.RealtimeEventPublisher;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.ConversationVO;
import com.tutor.platform.vo.PeerProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private static final String RECALLED_TEXT = "消息已撤回";

    /** message.content 列为 varchar(500)：统一在此兜底截断，任何调用方传入超长文案都不会写库失败 */
    private static final int CONTENT_MAX_LEN = 500;

    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final TutorMapper tutorMapper;
    private final SubjectMapper subjectMapper;
    private final RealtimeEventPublisher realtimeEventPublisher;

    @Override
    public void send(Long fromId, Long toId, Integer type, String content) {
        MessageEntity m = new MessageEntity();
        m.setFromId(fromId);
        m.setToId(toId);
        m.setType(type);
        m.setContent(content != null && content.length() > CONTENT_MAX_LEN
                ? content.substring(0, CONTENT_MAX_LEN) : content);
        m.setIsRead(0);
        m.setRecalled(0);
        m.setDeletedFrom(0);
        m.setDeletedTo(0);
        m.setCreateTime(LocalDateTime.now());
        messageMapper.insert(m);
        // 统一消息落库入口：插入成功后向接收人推送轻量变更事件（事务内提交后再推，失败不影响业务）
        realtimeEventPublisher.publishMessage(toId, type, m.getId(), fromId, m.getCreateTime());
    }

    @Override
    public List<MessageEntity> conversation(Long uid, Long otherId) {
        // 只拉私信（type=4），订单通知不进聊天记录；按当前用户可见性过滤逻辑删除
        List<MessageEntity> list = messageMapper.selectList(new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getType, 4)
                .and(w -> w.and(a -> a.eq(MessageEntity::getFromId, uid).eq(MessageEntity::getDeletedFrom, 0))
                        .or(o -> o.eq(MessageEntity::getToId, uid).eq(MessageEntity::getDeletedTo, 0)))
                .and(w -> w.eq(MessageEntity::getFromId, uid).eq(MessageEntity::getToId, otherId)
                        .or(o -> o.eq(MessageEntity::getFromId, otherId).eq(MessageEntity::getToId, uid)))
                // 先按时间倒序取最新 200 条，再反转成聊天流需要的升序，避免超过 200 条后最新消息看不到
                .orderByDesc(MessageEntity::getCreateTime)
                .orderByDesc(MessageEntity::getId)
                .last("limit 200"));
        java.util.Collections.reverse(list);
        for (MessageEntity m : list) {
            if (m.getRecalled() != null && m.getRecalled() == 1) {
                m.setContent(RECALLED_TEXT);
            }
        }
        // 进入对话：把对方发来、我未读的私信标记已读
        MessageEntity upd = new MessageEntity();
        upd.setIsRead(1);
        messageMapper.update(upd, new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getToId, uid)
                .eq(MessageEntity::getFromId, otherId)
                .eq(MessageEntity::getType, 4)
                .eq(MessageEntity::getIsRead, 0));
        return list;
    }

    @Override
    public List<ConversationVO> conversations(Long uid) {
        List<MessageEntity> msgs = messageMapper.selectList(new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getType, 4)
                .and(w -> w.and(a -> a.eq(MessageEntity::getFromId, uid).eq(MessageEntity::getDeletedFrom, 0))
                        .or(o -> o.eq(MessageEntity::getToId, uid).eq(MessageEntity::getDeletedTo, 0)))
                .orderByDesc(MessageEntity::getCreateTime));
        Map<Long, ConversationVO> map = new LinkedHashMap<>();
        for (MessageEntity m : msgs) {
            Long otherId = m.getFromId().equals(uid) ? m.getToId() : m.getFromId();
            ConversationVO cv = map.computeIfAbsent(otherId, k -> {
                ConversationVO v = new ConversationVO();
                v.setOtherId(k);
                v.setUnread(0);
                return v;
            });
            if (cv.getLastTime() == null || m.getCreateTime().isAfter(cv.getLastTime())) {
                boolean recalled = m.getRecalled() != null && m.getRecalled() == 1;
                cv.setLastContent(recalled ? RECALLED_TEXT : m.getContent());
                cv.setLastTime(m.getCreateTime());
            }
            if (m.getToId().equals(uid) && m.getIsRead() != null && m.getIsRead() == 0) {
                cv.setUnread(cv.getUnread() + 1);
            }
        }
        List<Long> ids = new ArrayList<>(map.keySet());
        if (!ids.isEmpty()) {
            Map<Long, UserEntity> users = userMapper.selectBatchIds(ids).stream()
                    .collect(Collectors.toMap(UserEntity::getId, u -> u, (a, b) -> a));
            map.forEach((k, v) -> {
                UserEntity u = users.get(k);
                if (u == null) {
                    v.setOtherName("用户" + k);
                    v.setOtherAvatar(null);
                } else {
                    v.setOtherName(u.getRealName() != null ? u.getRealName() : "用户" + k);
                    v.setOtherAvatar(u.getAvatar());
                }
            });
        }
        return new ArrayList<>(map.values());
    }

    @Override
    public PeerProfileVO peerProfile(Long uid, Long otherId) {
        if (otherId == null) {
            throw new BizException(400, "用户不存在");
        }
        UserEntity u = userMapper.selectById(otherId);
        if (u == null) {
            throw new BizException(404, "用户不存在");
        }
        int role = u.getRole() == null ? 0 : u.getRole();
        String roleLabel = role == 1 ? "学生" : role == 2 ? "老师" : role == 3 ? "管理员" : "用户";
        String realName = u.getRealName();
        String name = realName != null && !realName.trim().isEmpty() ? realName : "用户" + u.getId();
        String region = u.getRegion();
        PeerProfileVO.PeerProfileVOBuilder b = PeerProfileVO.builder()
                .userId(u.getId())
                .name(name)
                .role(role)
                .roleLabel(roleLabel)
                .avatar(u.getAvatar())
                .region(region);
        if (role == 2) {
            TutorEntity tutor = tutorMapper.selectOne(new LambdaQueryWrapper<TutorEntity>()
                    .eq(TutorEntity::getUserId, otherId)
                    .last("limit 1"));
            if (tutor != null) {
                SubjectEntity subject = tutor.getSubjectId() == null ? null : subjectMapper.selectById(tutor.getSubjectId());
                boolean certified = tutor.getCertStatus() != null && tutor.getCertStatus() == 2;
                if ((region == null || region.trim().isEmpty()) && tutor.getCity() != null && !tutor.getCity().trim().isEmpty()) {
                    region = tutor.getCity();
                }
                b.region(region)
                        .tutorId(tutor.getId())
                        .subjectName(subject == null ? null : subject.getName())
                        .grade(tutor.getGrade())
                        .price(tutor.getPrice())
                        .rating(tutor.getRating())
                        .city(tutor.getCity())
                        .school(certified ? tutor.getSchool() : null)
                        .major(certified ? tutor.getMajor() : null)
                        .gradeLevel(certified ? tutor.getGradeLevel() : null)
                        .introduce(tutor.getIntroduce())
                        .certStatus(tutor.getCertStatus());
            }
        }
        return b.build();
    }

    /** 通知正文中的订单号写法：订单号：20261220102047160406、（订单 2026...）、订单 2026...（兼容半角冒号、空格与括号） */
    private static final Pattern ORDER_NO_PATTERN = Pattern.compile("订单(?:号)?\\s*[：:]?\\s*([A-Za-z0-9]{6,})");

    @Override
    public List<MessageEntity> listByUser(Long uid) {
        // 通知列表只展示通知类消息（type 1/2/3），不混入私信 type=4
        List<MessageEntity> list = messageMapper.selectList(new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getToId, uid)
                .in(MessageEntity::getType, 1, 2, 3)
                .eq(MessageEntity::getDeletedTo, 0)
                .orderByDesc(MessageEntity::getCreateTime));
        fillRelatedOrderNo(list);
        return list;
    }

    /** 从通知正文解析关联订单号写入非持久化字段，供两端通知详情结构化展示 */
    private void fillRelatedOrderNo(List<MessageEntity> list) {
        if (list == null || list.isEmpty()) return;
        for (MessageEntity m : list) {
            if (m == null || m.getType() == null || m.getType() == 4 || m.getContent() == null) continue;
            Matcher matcher = ORDER_NO_PATTERN.matcher(m.getContent());
            if (matcher.find()) {
                m.setRelatedOrderNo(matcher.group(1));
            }
        }
    }

    @Override
    public int unreadCount(Long uid) {
        Map<String, Integer> m = unreadCounts(uid);
        return m.get("total");
    }

    @Override
    public Map<String, Integer> unreadCounts(Long uid) {
        List<MessageEntity> list = messageMapper.selectList(new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getToId, uid)
                .eq(MessageEntity::getIsRead, 0)
                .eq(MessageEntity::getDeletedTo, 0));
        int notice = 0;
        int chat = 0;
        for (MessageEntity m : list) {
            if (m.getType() != null && m.getType() == 4) {
                chat++;
            } else {
                notice++;
            }
        }
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("noticeUnread", notice);
        m.put("privateUnread", chat);
        m.put("total", notice + chat);
        return m;
    }

    @Override
    public void markRead(Long uid) {
        MessageEntity upd = new MessageEntity();
        upd.setIsRead(1);
        messageMapper.update(upd, new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getToId, uid)
                .in(MessageEntity::getType, 1, 2, 3)
                .eq(MessageEntity::getIsRead, 0)
                .eq(MessageEntity::getDeletedTo, 0));
    }

    @Override
    public void deleteRead(Long uid) {
        MessageEntity upd = new MessageEntity();
        upd.setDeletedTo(1);
        messageMapper.update(upd, new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getToId, uid)
                .eq(MessageEntity::getIsRead, 1)
                .ne(MessageEntity::getType, 4)
                .eq(MessageEntity::getDeletedTo, 0));
    }

    @Override
    public void markOneRead(Long uid, Long msgId) {
        MessageEntity upd = new MessageEntity();
        upd.setIsRead(1);
        messageMapper.update(upd, new LambdaQueryWrapper<MessageEntity>()
                .eq(MessageEntity::getId, msgId)
                .eq(MessageEntity::getToId, uid));
    }

    @Override
    public void recall(Long uid, Long msgId) {
        MessageEntity m = msgId == null ? null : messageMapper.selectById(msgId);
        if (m == null) {
            throw new BizException(404, "消息不存在");
        }
        if (!Objects.equals(m.getFromId(), uid)) {
            throw new BizException(403, "只能撤回自己发送的消息");
        }
        if (m.getType() == null || m.getType() != 4) {
            throw new BizException(400, "仅私信支持撤回");
        }
        if (m.getRecalled() != null && m.getRecalled() == 1) {
            return;
        }
        if (m.getCreateTime() != null && m.getCreateTime().isBefore(LocalDateTime.now().minusMinutes(2))) {
            throw new BizException(400, "消息发送已超过 2 分钟，无法撤回，可删除该消息");
        }
        MessageEntity upd = new MessageEntity();
        upd.setId(msgId);
        upd.setRecalled(1);
        upd.setRecalledTime(LocalDateTime.now());
        messageMapper.updateById(upd);
        // 向会话对端推送撤回提示，避免关闭轮询后对端看不到撤回
        realtimeEventPublisher.publishRecall(m.getToId(), uid, upd.getRecalledTime());
    }

    @Override
    public void deleteMessage(Long uid, Long msgId) {
        MessageEntity m = msgId == null ? null : messageMapper.selectById(msgId);
        if (m == null) {
            throw new BizException(404, "消息不存在");
        }
        boolean isFrom = Objects.equals(m.getFromId(), uid);
        boolean isTo = Objects.equals(m.getToId(), uid);
        if (!isFrom && !isTo) {
            throw new BizException(403, "无权删除该消息");
        }
        LambdaUpdateWrapper<MessageEntity> uw = new LambdaUpdateWrapper<MessageEntity>()
                .eq(MessageEntity::getId, msgId);
        if (isFrom) {
            uw.set(MessageEntity::getDeletedFrom, 1);
        }
        if (isTo) {
            uw.set(MessageEntity::getDeletedTo, 1);
        }
        messageMapper.update(null, uw);
    }
}