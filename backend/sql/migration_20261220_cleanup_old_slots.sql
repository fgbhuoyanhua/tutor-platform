-- 2026-12-20 历史数据清洗：把早期遗留的旧时段统一映射到现行四档时段
-- 旧时段：08:00-10:00 / 14:00-16:00 / 15:00-17:00
-- 现行四档：09:00-11:00、13:00-15:00、16:00-18:00、19:00-21:00
-- 说明：唯一索引 uk_slot_active 只约束 status IN (0,1,2) 的有效占位订单；
--      本次清洗涉及的历史订单均为已完成(3)/已取消(4)/已拒绝(5)，不会触发唯一键冲突。

UPDATE appointment
SET time_slot = CASE time_slot
    WHEN '08:00-10:00' THEN '09:00-11:00'
    WHEN '14:00-16:00' THEN '13:00-15:00'
    WHEN '15:00-17:00' THEN '16:00-18:00'
    ELSE time_slot
END
WHERE time_slot IN ('08:00-10:00', '14:00-16:00', '15:00-17:00');

-- 候补表同样统一为四档时段，避免历史候补记录与新时段不一致
UPDATE slot_waitlist
SET time_slot = CASE time_slot
    WHEN '08:00-10:00' THEN '09:00-11:00'
    WHEN '14:00-16:00' THEN '13:00-15:00'
    WHEN '15:00-17:00' THEN '16:00-18:00'
    ELSE time_slot
END
WHERE time_slot IN ('08:00-10:00', '14:00-16:00', '15:00-17:00');

-- 校验：结果应为 0
-- SELECT COUNT(*) AS old_slot_left FROM appointment
-- WHERE time_slot NOT IN ('09:00-11:00','13:00-15:00','16:00-18:00','19:00-21:00');
-- SELECT COUNT(*) AS old_slot_left FROM slot_waitlist
-- WHERE time_slot NOT IN ('09:00-11:00','13:00-15:00','16:00-18:00','19:00-21:00');