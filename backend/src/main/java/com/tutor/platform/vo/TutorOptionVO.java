package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 管理端违规筛选下拉：去重后的老师账号列表 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorOptionVO {

    /** 老师 user.id */
    private Long tutorId;
    private String tutorName;
    private String subjectName;
    /** 0待审核 1已上架 2已下架 3未通过；无家教信息为 null */
    private Integer tutorStatus;
}