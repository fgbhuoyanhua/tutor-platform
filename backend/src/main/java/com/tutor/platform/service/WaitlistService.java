package com.tutor.platform.service;

import com.tutor.platform.dto.WaitlistCreateDTO;
import com.tutor.platform.vo.WaitlistVO;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 时段候补队列：加入/取消/释放通知/过期顺延/下单转化 */
public interface WaitlistService {

    Long join(Long studentId, WaitlistCreateDTO dto);

    List<WaitlistVO> my(Long studentId);

    void cancel(Long studentId, Long waitlistId);

    /** 时段释放后通知队首（按 create_time, id 升序；条件更新防重复通知） */
    void onSlotReleased(Long tutorUserId, LocalDate appointDate, String timeSlot);

    /** 学生下单成功后把对应等待/已通知候补标记为已转化 */
    void onOrderCreated(Long studentId, Long tutorUserId, LocalDate appointDate, String timeSlot);

    /** 扫描已过期通知（status=1 且 expire_time<=now），置为已过期并顺延通知下一个；返回过期条数 */
    int expireOnce(LocalDateTime now);
}