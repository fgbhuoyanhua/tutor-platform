package com.tutor.platform.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** 日期例外条目（仅老师本人可见，含备注） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TutorAvailabilityExceptionVO {

    private Long id;

    /** 例外日期，JSON 序列化为 YYYY-MM-DD */
    private LocalDate date;

    private String timeSlot;

    private Boolean available;

    private String note;
}
