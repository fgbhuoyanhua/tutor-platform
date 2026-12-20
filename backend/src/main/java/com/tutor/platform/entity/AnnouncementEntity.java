package com.tutor.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统公告：管理员发布，公开接口只返回 status=1（已发布）。
 */
@Data
@TableName("announcement")
public class AnnouncementEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String content;

    /** 0草稿 1已发布 */
    private Integer status;

    /** 1置顶 */
    private Integer pinned;

    private Long createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** 当前登录用户是否已读（非表字段） */
    @TableField(exist = false)
    private Boolean isRead;
}