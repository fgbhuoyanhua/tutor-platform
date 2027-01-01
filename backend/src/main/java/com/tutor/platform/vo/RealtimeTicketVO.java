package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** WebSocket 一次性连接票据响应 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RealtimeTicketVO {

    /** 一次性随机票据，仅用于 WebSocket 握手 query 参数，禁止放进 JWT 或日志 */
    private String ticket;

    /** 票据有效期（秒） */
    private long expiresIn;
}
