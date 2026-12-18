package com.tutor.platform.dto;

import lombok.Data;

import java.time.LocalDate;

/** 加入候补请求体：tutorId 为家教信息 tutor.id（与下单接口同口径） */
@Data
public class WaitlistCreateDTO {

    private Long tutorId;

    private LocalDate appointDate;

    private String timeSlot;
}