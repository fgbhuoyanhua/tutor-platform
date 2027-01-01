package com.tutor.platform.service;

import com.tutor.platform.dto.TutorAvailabilityBatchExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilityExceptionDTO;
import com.tutor.platform.dto.TutorAvailabilitySaveDTO;
import com.tutor.platform.vo.TutorAvailabilityVO;
import com.tutor.platform.vo.TutorSlotVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 教师可授课时间管理（一期）：周模板 + 日期例外 + 公开区间查询 + 纯可用性判断
 * 注意：一期 isAvailable 仅供单测与二期调用，不得在订单/调课/候补流程中调用
 */
public interface TutorAvailabilityService {

    TutorAvailabilityVO getMyAvailability(Long tutorUserId);

    TutorAvailabilityVO saveMyAvailability(Long tutorUserId, TutorAvailabilitySaveDTO dto);

    TutorAvailabilityVO saveException(Long tutorUserId, TutorAvailabilityExceptionDTO dto);

    /** 批量设置日期例外（区间 × 指定时段/四档；停课同样触发通知与候补清理） */
    TutorAvailabilityVO saveExceptionBatch(Long tutorUserId, TutorAvailabilityBatchExceptionDTO dto);

    TutorAvailabilityVO deleteException(Long tutorUserId, String date, String timeSlot);

    /** 清理过期日期例外（exception_date < today）；tutorUserId 为空表示清理全部老师，返回删除条数 */
    int cleanupExpiredExceptions(Long tutorUserId);

    List<TutorSlotVO> getAvailableSlots(Long tutorUserId, String startDate, String endDate);

    boolean isAvailable(Long tutorUserId, LocalDate date, String timeSlot);
}
