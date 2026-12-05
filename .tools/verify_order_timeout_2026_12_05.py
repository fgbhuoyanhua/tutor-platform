# -*- coding: utf-8 -*-
"""
老师超时未确认全链路验证脚本（2026-12-05）
用法：
  python .tools/verify_order_timeout_2026_12_05.py prepare
  python .tools/verify_order_timeout_2026_12_05.py create 2027-06-01 09:00-11:00
  python .tools/verify_order_timeout_2026_12_05.py watch <orderId> 70
  python .tools/verify_order_timeout_2026_12_05.py state <orderId>
  python .tools/verify_order_timeout_2026_12_05.py concurrency 2027-06-01 14:00-16:00
  python .tools/verify_order_timeout_2026_12_05.py admin-create 2027-06-02 09:00-11:00
  python .tools/verify_order_timeout_2026_12_05.py admin-actions <orderId>
  python .tools/verify_order_timeout_2026_12_05.py cleanup
说明：脚本会登录 student01/tutor01/admin，读 MySQL 用 root/root；测试账号 stutest1205 注册 role=1。
"""
import json
import os
import sys
import time
import threading
import urllib.request
import urllib.error
import urllib.parse
import io

import pymysql

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")

BASE = "http://127.0.0.1:8080/api"
STATE = r"E:\毕业设计\_tmp\otx_state.json"
DB = dict(host="127.0.0.1", port=3306, user="root", password="root",
          database="tutor_platform", charset="utf8mb4", autocommit=True)


def load_state():
    if os.path.exists(STATE):
        with open(STATE, encoding="utf-8") as f:
            return json.load(f)
    return {"orders": [], "baseline": {}}


def save_state(s):
    os.makedirs(os.path.dirname(STATE), exist_ok=True)
    with open(STATE, "w", encoding="utf-8") as f:
        json.dump(s, f, ensure_ascii=False, indent=2)


def call(method, path, token=None, data=None, timeout=15):
    body = json.dumps(data, ensure_ascii=False).encode("utf-8") if data is not None else None
    req = urllib.request.Request(BASE + path, data=body, method=method)
    req.add_header("Content-Type", "application/json; charset=utf-8")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8"))


def login(username, password="123456"):
    status, body = call("POST", "/auth/login", data={"username": username, "password": password})
    if status != 200 or body.get("code") != 200:
        raise RuntimeError("登录失败 %s: %s %s" % (username, status, body))
    return body["data"]["token"]


def db():
    return pymysql.connect(**DB)


def one(cur, sql, args=None):
    cur.execute(sql, args or ())
    return cur.fetchone()


def order_row(cur, oid):
    return one(cur, "SELECT id,order_no,student_id,tutor_id,status,remind_count,last_remind_time,"
                    "cancel_reason,cancel_note,active_flag,create_time FROM appointment WHERE id=%s", (oid,))


def print_row(r):
    if not r:
        print("  (order not found)")
        return
    print("  id=%s no=%s student=%s tutor=%s status=%s remind=%s last=%s cancel=%s note=%s active=%s create=%s" % r)


def cmd_prepare():
    s = load_state()
    c = db(); cur = c.cursor()
    cur.execute("SELECT COUNT(*),MAX(id) FROM message")
    msg_count, msg_max = one(cur, "SELECT COUNT(*),MAX(id) FROM message")
    cur.execute("SELECT COUNT(*),MAX(id) FROM tutor_violation")
    vio_count, vio_max = one(cur, "SELECT COUNT(*),MAX(id) FROM tutor_violation")
    cur.execute("SELECT COUNT(*),MAX(id) FROM admin_log")
    log_count, log_max = one(cur, "SELECT COUNT(*),MAX(id) FROM admin_log")
    s["baseline"] = {
        "msg_max": msg_max or 0, "vio_max": vio_max or 0, "log_max": log_max or 0,
        "msg_count": msg_count, "vio_count": vio_count, "log_count": log_count,
        "user_total": one(cur, "SELECT COUNT(*) FROM user")[0],
        "tutor_total": one(cur, "SELECT COUNT(*) FROM tutor")[0],
        "appointment_total": one(cur, "SELECT COUNT(*) FROM appointment")[0],
        "tutor01_credit": one(cur, "SELECT credit_score,violation_count FROM tutor WHERE user_id=2"),
    }
    # 临时学生账号（role=1），用于并发抢同一时段
    row = one(cur, "SELECT id FROM user WHERE username='stutest1205'")
    if row:
        s["student2_id"] = row[0]
    else:
        st, body = call("POST", "/auth/register", data={
            "username": "stutest1205", "phone": "13900001206", "code": "123456",
            "password": "123456", "realName": "测试学生乙", "role": 1})
        if st != 200 or body.get("code") != 200:
            raise RuntimeError("临时学生注册失败: %s %s" % (st, body))
        s["student2_id"] = one(cur, "SELECT id FROM user WHERE username='stutest1205'")[0]
    s["tokens"] = {
        "student": login("student01"), "tutor": login("tutor01"), "admin": login("admin"),
        "student2": login("stutest1205"),
    }
    save_state(s)
    print(json.dumps(s["baseline"], ensure_ascii=False, default=str))
    print("student2_id=", s["student2_id"])
    c.close()


def create_order(token, date, slot, who="student"):
    st, body = call("POST", "/appointments", token, {"tutorId": 1, "subjectId": 1,
                                                   "appointDate": date, "timeSlot": slot})
    print("create[%s] %s %s" % (who, st, body))
    if st == 200 and body.get("code") == 200:
        return body.get("data")
    return None


def cmd_create(date, slot):
    s = load_state()
    oid = create_order(s["tokens"]["student"], date, slot)
    if oid:
        c = db(); cur = c.cursor()
        r = order_row(cur, oid)
        print_row(r)
        s["orders"].append({"id": oid, "orderNo": r[1], "kind": "chain", "date": date, "slot": slot})
        s["current"] = oid
        save_state(s)
        c.close()


def cmd_watch(oid, seconds):
    c = db(); cur = c.cursor()
    start = time.time()
    last = None
    seen_msg = set()
    while time.time() - start <= seconds:
        r = order_row(cur, oid)
        key = (r[4], r[5], r[7], r[8], r[9]) if r else None
        if key != last:
            t = round(time.time() - start, 1)
            print("[%6.1fs] 状态变化:" % t)
            print_row(r)
            last = key
        cur.execute("SELECT id,to_id,content,create_time FROM message WHERE id>%s AND to_id IN (2,4) "
                    "ORDER BY id", (load_state()["baseline"]["msg_max"],))
        for m in cur.fetchall():
            if m[0] not in seen_msg:
                seen_msg.add(m[0])
                print("    消息 #%s -> user=%s: %s" % (m[0], m[1], m[2]))
        time.sleep(1)
    c.close()


def cmd_state(oid):
    c = db(); cur = c.cursor()
    print_row(order_row(cur, oid))
    cur.execute("SELECT COUNT(*) FROM appointment WHERE tutor_id=2 AND appoint_date=%s AND time_slot=%s AND active_flag=1",
                (one(cur, "SELECT appoint_date FROM appointment WHERE id=%s", (oid,))[0],
                 one(cur, "SELECT time_slot FROM appointment WHERE id=%s", (oid,))[0]))
    print("  active same slot:", cur.fetchone()[0])
    c.close()


def cmd_concurrency(date, slot):
    s = load_state()
    results = []

    def worker(name, token):
        st, body = call("POST", "/appointments", token,
                        {"tutorId": 1, "subjectId": 1, "appointDate": date, "timeSlot": slot})
        results.append((name, st, body))

    ts = [threading.Thread(target=worker, args=("student01", s["tokens"]["student"])),
          threading.Thread(target=worker, args=("stutest1205", s["tokens"]["student2"]))]
    for t in ts:
        t.start()
    for t in ts:
        t.join()
    print(json.dumps(results, ensure_ascii=False, indent=2))
    ok = [x for x in results if x[1] == 200 and x[2].get("code") == 200]
    c = db(); cur = c.cursor()
    cur.execute("SELECT id,order_no,student_id,status FROM appointment WHERE tutor_id=2 AND appoint_date=%s "
                "AND time_slot=%s AND active_flag=1", (date, slot))
    rows = cur.fetchall()
    print("active rows:", rows)
    for row in rows:
        s["orders"].append({"id": row[0], "orderNo": row[1], "kind": "concurrency", "date": date, "slot": slot})
    # 清理本次并发成功的订单：对应学生取消（同时验证 cancel_reason=student）
    for row in rows:
        token = s["tokens"]["student2"] if row[2] == s["student2_id"] else s["tokens"]["student"]
        st, body = call("PUT", "/appointments/%s/cancel" % row[0], token)
        print("cancel", row[0], st, body)
        print_row(order_row(cur, row[0]))
    save_state(s)
    c.close()


def cmd_admin_create(date, slot):
    s = load_state()
    oid = create_order(s["tokens"]["student"], date, slot)
    if oid:
        c = db(); cur = c.cursor()
        r = order_row(cur, oid)
        print_row(r)
        s["orders"].append({"id": oid, "orderNo": r[1], "kind": "admin", "date": date, "slot": slot})
        save_state(s)
        c.close()


def cmd_admin_actions(oid):
    s = load_state()
    admin = s["tokens"]["admin"]
    print("== remind")
    print(call("PUT", "/admin/orders/%s/remind" % oid, admin))
    print("== violation")
    print(call("PUT", "/admin/orders/%s/violation" % oid, admin))
    print("== cancel")
    print(call("PUT", "/admin/orders/%s/cancel?reason=%s" % (oid, urllib.parse.quote("老师一直不确认，管理员代取消")), admin))
    c = db(); cur = c.cursor()
    print_row(order_row(cur, oid))
    cur.execute("SELECT id,tutor_id,type,deduct,reason,operator_id FROM tutor_violation ORDER BY id DESC LIMIT 3")
    print("violations:", cur.fetchall())
    cur.execute("SELECT id,admin_id,action,target_type,target_id,detail FROM admin_log ORDER BY id DESC LIMIT 5")
    print("admin_logs:", cur.fetchall())
    c.close()


def cmd_cleanup():
    s = load_state()
    c = db(); cur = c.cursor()
    ids = [o["id"] for o in s.get("orders", [])]
    nos = [o["orderNo"] for o in s.get("orders", [])]
    # 删除测试订单（先删 reschedule 若有引用，再删 appointment）
    if ids:
        fmt = ",".join(["%s"] * len(ids))
        cur.execute("DELETE FROM reschedule WHERE order_id IN (%s)" % fmt, ids)
        cur.execute("DELETE FROM appointment WHERE id IN (%s)" % fmt, ids)
        print("deleted appointments:", cur.rowcount)
    # 删除包含测试订单号的站内消息
    for no in nos:
        cur.execute("DELETE FROM message WHERE content LIKE %s", ("%" + no + "%",))
        print("deleted messages for", no, cur.rowcount)
    # 删除本轮新增的违规记录与管理员日志
    cur.execute("DELETE FROM tutor_violation WHERE id>%s", (s["baseline"]["vio_max"],))
    print("deleted violations:", cur.rowcount)
    cur.execute("DELETE FROM admin_log WHERE id>%s", (s["baseline"]["log_max"],))
    print("deleted admin logs:", cur.rowcount)
    # 恢复 tutor01 信用分与违规计数
    base = s["baseline"]["tutor01_credit"]
    cur.execute("UPDATE tutor SET credit_score=%s, violation_count=%s WHERE user_id=2",
                (base[0], base[1]))
    print("restored tutor01 credit:", base)
    # 删除临时学生账号
    cur.execute("DELETE FROM message WHERE to_id=%s OR from_id=%s", (s["student2_id"], s["student2_id"]))
    cur.execute("DELETE FROM user WHERE id=%s AND username='stutest1205'", (s["student2_id"],))
    print("deleted temp student:", cur.rowcount)
    # 最终基线
    print("user_total=", one(cur, "SELECT COUNT(*) FROM user")[0])
    print("tutor_total=", one(cur, "SELECT COUNT(*) FROM tutor")[0])
    print("appointment_total=", one(cur, "SELECT COUNT(*) FROM appointment")[0])
    c.close()


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd == "prepare":
        cmd_prepare()
    elif cmd == "create":
        cmd_create(sys.argv[2], sys.argv[3])
    elif cmd == "watch":
        cmd_watch(int(sys.argv[2]), int(sys.argv[3]))
    elif cmd == "state":
        cmd_state(int(sys.argv[2]))
    elif cmd == "concurrency":
        cmd_concurrency(sys.argv[2], sys.argv[3])
    elif cmd == "admin-create":
        cmd_admin_create(sys.argv[2], sys.argv[3])
    elif cmd == "admin-actions":
        cmd_admin_actions(int(sys.argv[2]))
    elif cmd == "cleanup":
        cmd_cleanup()
    else:
        print(__doc__)
