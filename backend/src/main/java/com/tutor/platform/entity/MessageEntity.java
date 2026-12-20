package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息表
 */
@Data
@TableName("message")
public class MessageEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long fromId;

    private Long toId;

    /** 1预约 2订单 3系统 */
    private Integer type;

    private String content;

    /** 0未读 1已读 */
    private Integer isRead;

    private LocalDateTime createTime;

    /** 0正常 1已撤回（仅私信） */
    private Integer recalled;

    private LocalDateTime recalledTime;

    /** 发送方是否已删除 */
    private Integer deletedFrom;

    /** 接收方是否已删除 */
    private Integer deletedTo;

    /** 非数据库字段：从通知正文“订单号：xxx”解析出的关联订单号，便于详情页单独展示 */
    @TableField(exist = false)
    private String relatedOrderNo;
}
