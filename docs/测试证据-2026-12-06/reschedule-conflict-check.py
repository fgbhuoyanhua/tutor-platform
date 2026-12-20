import pymysql
import json

conn = pymysql.connect(
    host="127.0.0.1", port=3306, user="root", password="root",
    database="tutor_platform", charset="utf8mb4", autocommit=False,
)
cur = conn.cursor(pymysql.cursors.DictCursor)
result = {}
try:
    cur.execute("SELECT COUNT(*) AS c FROM appointment")
    result["appointment_before"] = cur.fetchone()["c"]

    cur.execute("SHOW CREATE TABLE appointment")
    ddl = cur.fetchone()["Create Table"]
    result["uk_slot_active"] = [ln.strip() for ln in ddl.splitlines() if "uk_slot_active" in ln]

    old_date = "2029-04-09"
    target_date = "2029-04-10"
    slot = "03:00-05:00"

    cur.execute(
        "INSERT INTO appointment "
        "(order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, total_price, "
        " status, pay_status, create_time, remind_count) "
        "VALUES (%s, 4, 2, 1, %s, %s, 100.00, 1, 0, NOW(), 0)",
        ("CHK-RS-A-" + "20261206", old_date, slot),
    )
    a_id = cur.lastrowid
    cur.execute(
        "INSERT INTO appointment "
        "(order_no, student_id, tutor_id, subject_id, appoint_date, time_slot, total_price, "
        " status, pay_status, create_time, remind_count) "
        "VALUES (%s, 4, 3, 1, %s, %s, 100.00, 1, 0, NOW(), 0)",
        ("CHK-RS-B-" + "20261206", target_date, slot),
    )
    b_id = cur.lastrowid

    cur.execute(
        "SELECT id, tutor_id, appoint_date, time_slot, status, active_flag "
        "FROM appointment WHERE id IN (%s, %s) ORDER BY id", (a_id, b_id)
    )
    result["inserted"] = cur.fetchall()

    cur.execute(
        "SELECT COUNT(*) AS c FROM appointment WHERE tutor_id = 2 "
        "AND appoint_date = %s AND time_slot = %s AND status IN (0,1,2)",
        (target_date, slot),
    )
    result["count_conflict_for_tutor_2_at_target"] = cur.fetchone()["c"]

    # 模拟 rescheduleAccept 的第 459~461 行：只改订单时间，不做学生冲突校验
    cur.execute(
        "UPDATE appointment SET appoint_date = %s, time_slot = %s WHERE id = %s",
        (target_date, slot, a_id),
    )
    result["update_rows"] = cur.rowcount

    cur.execute(
        "SELECT id, tutor_id, appoint_date, time_slot, status, active_flag "
        "FROM appointment WHERE student_id = 4 AND appoint_date = %s AND time_slot = %s "
        "AND status IN (0,1,2) ORDER BY id",
        (target_date, slot),
    )
    result["student_active_at_target_after_accept"] = cur.fetchall()
    result["student_active_count_after_accept"] = len(result["student_active_at_target_after_accept"])
    result["defect_confirmed"] = result["student_active_count_after_accept"] > 1
finally:
    conn.rollback()
    cur.execute("SELECT COUNT(*) AS c FROM appointment")
    result["appointment_after_rollback"] = cur.fetchone()["c"]
    cur.execute("SELECT COUNT(*) AS c FROM appointment WHERE order_no LIKE 'CHK-RS-%'")
    result["test_rows_after_rollback"] = cur.fetchone()["c"]
    cur.close()
    conn.close()

print(json.dumps(result, ensure_ascii=False, indent=2, default=str))
