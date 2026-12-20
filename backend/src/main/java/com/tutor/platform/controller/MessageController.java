package com.tutor.platform.controller;

import com.tutor.platform.common.ApiResponse;
import com.tutor.platform.common.BizException;
import com.tutor.platform.common.RateLimitService;
import com.tutor.platform.common.UserContext;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tutor.platform.dto.SendMessageDTO;
import com.tutor.platform.entity.MessageEntity;
import com.tutor.platform.entity.UserEntity;
import com.tutor.platform.mapper.UserMapper;
import com.tutor.platform.service.MessageService;
import com.tutor.platform.vo.ConversationVO;
import com.tutor.platform.vo.PeerProfileVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 消息接口：站内消息列表、未读数、全部已读、私信收发
 */
@Tag(name = "消息")
@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;
    private final RateLimitService rateLimitService;
    private final UserMapper userMapper;

    @Value("${app.contact.email:}")
    private String contactEmail;
    @Value("${app.contact.phone:}")
    private String contactPhone;
    @Value("${app.contact.qq:}")
    private String contactQq;
    @Value("${app.contact.wechat:}")
    private String contactWechat;

    @Operation(summary = "管理员联系方式（公开，未登录可读，用于忘记密码说明与联系管理员入口）")
    @GetMapping("/admin-contact")
    public ApiResponse<Map<String, Object>> adminContact() {
        Map<String, Object> m = new LinkedHashMap<>();
        UserEntity admin = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getRole, 3).orderByAsc(UserEntity::getId).last("limit 1"));
        m.put("adminId", admin == null ? null : admin.getId());
        m.put("adminName", admin == null ? "平台管理员" : admin.getRealName());
        m.put("email", contactEmail);
        m.put("phone", contactPhone);
        m.put("qq", contactQq);
        m.put("wechat", contactWechat);
        m.put("tip", "当前不支持自助短信找回密码，请联系管理员重置密码");
        return ApiResponse.ok(m);
    }

    @Operation(summary = "未读消息数（按通知/私信分开统计）")
    @GetMapping("/unread-counts")
    public ApiResponse<Map<String, Integer>> unreadCounts() {
        return ApiResponse.ok(messageService.unreadCounts(UserContext.getUid()));
    }

    @Operation(summary = "撤回自己的私信（2 分钟内）")
    @PostMapping("/{id}/recall")
    public ApiResponse<Void> recall(@PathVariable Long id) {
        messageService.recall(UserContext.getUid(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "删除单条消息（只对自己隐藏）")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteMessage(@PathVariable Long id) {
        messageService.deleteMessage(UserContext.getUid(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "学生/老师互发私信")
    @PostMapping
    public ApiResponse<Void> send(@Valid @RequestBody SendMessageDTO dto,
                                  HttpServletRequest request) {
        rateLimitService.checkMessage(UserContext.getUid(), request);
        if (dto.getToId().equals(UserContext.getUid())) {
            // 业务错误必须走 BizException，由全局异常处理统一写 4xx + JSON；
            // 直接 return ApiResponse.fail 会变成 HTTP 200 + body.code=500，HTTP 语义与 body 不一致
            throw new BizException(400, "不能给自己发消息");
        }
        messageService.send(UserContext.getUid(), dto.getToId(), 4, dto.getContent().trim());
        return ApiResponse.ok();
    }

    @Operation(summary = "我的私信会话列表")
    @GetMapping("/conversations")
    public ApiResponse<List<ConversationVO>> conversations() {
        return ApiResponse.ok(messageService.conversations(UserContext.getUid()));
    }

    @Operation(summary = "与某人的对话记录（进入时自动已读对方私信）")
    @GetMapping("/conversation/{otherId}")
    public ApiResponse<List<MessageEntity>> conversation(@PathVariable Long otherId) {
        return ApiResponse.ok(messageService.conversation(UserContext.getUid(), otherId));
    }

    @Operation(summary = "私聊头像资料卡（公开展示字段）")
    @GetMapping("/peer/{userId}")
    public ApiResponse<PeerProfileVO> peerProfile(@PathVariable Long userId) {
        return ApiResponse.ok(messageService.peerProfile(UserContext.getUid(), userId));
    }

    @Operation(summary = "我的消息列表")
    @GetMapping
    public ApiResponse<List<MessageEntity>> list() {
        return ApiResponse.ok(messageService.listByUser(UserContext.getUid()));
    }

    @Operation(summary = "未读消息数")
    @GetMapping("/unread")
    public ApiResponse<Integer> unreadCount() {
        return ApiResponse.ok(messageService.unreadCount(UserContext.getUid()));
    }

    @Operation(summary = "全部标记已读")
    @PutMapping("/read")
    public ApiResponse<Void> markRead() {
        messageService.markRead(UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "删除所有已读消息")
    @DeleteMapping("/read")
    public ApiResponse<Void> deleteRead() {
        messageService.deleteRead(UserContext.getUid());
        return ApiResponse.ok();
    }

    @Operation(summary = "单条消息标记已读")
    @PutMapping("/{id}/read")
    public ApiResponse<Void> markOneRead(@PathVariable Long id) {
        messageService.markOneRead(UserContext.getUid(), id);
        return ApiResponse.ok();
    }
}
