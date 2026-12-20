package com.tutor.platform.service;

import com.tutor.platform.vo.BillVO;
import com.tutor.platform.vo.ComplaintVO;
import com.tutor.platform.dto.ComplaintCreateDTO;
import com.tutor.platform.vo.TutorViolationVO;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 治理与账单服务：
 * <ul>
 *   <li>老师课时账单（订单快照，按月聚合 + 逐笔明细）</li>
 *   <li>老师信用分与违规记录（投诉成立 / 完成订单加分）</li>
 *   <li>投诉举报：学生提交 → 管理员处理（成立自动扣分并记违规）</li>
 * </ul>
 */
public interface GovernanceService {

    /** 老师课时账单：month 形如 2026-11 */
    BillVO bill(Long tutorUserId, String month);

    /** 账单 CSV（UTF-8 带 BOM，Excel 直接打开不乱码） */
    String billCsv(Long tutorUserId, String month);

    /** 学生提交投诉 */
    ComplaintVO submitComplaint(Long complainantId, ComplaintCreateDTO dto);

    /** 投诉人查看自己提交的投诉 */
    List<ComplaintVO> myComplaints(Long complainantId);

    /** 管理员：投诉列表（status 为空则全部） */
    List<ComplaintVO> adminComplaints(Integer status);

    /**
     * 管理员处理投诉。
     *
     * @param accept    true 成立 / false 驳回
     * @param deduct    成立时扣减信用分（1~50，驳回时忽略）
     * @param note      处理说明（驳回必填）
     */
    ComplaintVO handleComplaint(Long complaintId, boolean accept, Integer deduct, String note, Long adminId);

    /** 订单完成：老师 +1 信用分（由订单状态机保证同一订单只调一次） */
    void onOrderFinished(Long tutorUserId);

    /** 管理员：违规记录列表（tutorId 为空查全部，按时间倒序） */
    List<TutorViolationVO> violations(Long tutorId, Integer limit);

    /**
     * 记录一次老师违规（超时未确认等）。
     *
     * @param type        1投诉成立 2超时未确认 3频繁拒绝
     * @param deduct      扣减信用分，0 表示只警告不扣分
     * @param operatorId  操作管理员，系统执行为 null
     */
    void recordViolation(Long tutorUserId, Integer type, String refType, Long refId,
                         int deduct, String reason, Long operatorId);

    /** 学生上传投诉证据（jpg/png/pdf，≤5MB），返回后端访问路径 */
    String uploadEvidence(Long userId, MultipartFile file);

    /** 管理员手动调整老师信用分（-50~50，需填写原因） */
    void adjustCredit(Long tutorUserId, int delta, String reason, Long adminId);

    /** 管理员撤销一条有效违规记录：恢复对应信用分并通知老师（不自动回退当月处罚档位） */
    void revokeViolation(Long violationId, String reason, Long adminId);

    /** 读取投诉证据（本人 / 管理员可读） */
    Resource loadEvidence(Long requesterId, Integer requesterRole, Long ownerUserId, String fileName);
}
