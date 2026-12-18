package com.tutor.platform.dto;

import lombok.Data;

/** 公告新增/编辑请求体 */
@Data
public class AnnouncementSaveDTO {

    private String title;

    private String content;

    /** 0不置顶 1置顶，默认 0 */
    private Integer pinned;
}