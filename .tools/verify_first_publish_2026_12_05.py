# -*- coding: utf-8 -*-
"""
2026-12-05 老师「首次发布」路径验证脚本（API 侧）
用法：
    python .tools/verify_first_publish_2026_12_05.py prepare   # 注册测试老师，返回 uid
    python .tools/verify_first_publish_2026_12_05.py state      # 打印 user/tutor 当前状态
    python .tools/verify_first_publish_2026_12_05.py audit      # 管理员审核通过该老师最新一条家教信息
    python .tools/verify_first_publish_2026_12_05.py cleanup    # 删除测试账号与其家教信息，打印基线
说明：界面点击由 adb 手工完成，本脚本只负责注册/审核/查库/清理与留证。
"""
import io
import json
import sys
import urllib.error
import urllib.request

import pymysql

API = "http://127.0.0.1:8080/api"
USERNAME = "tutortest1205"
PHONE = "13900001205"
PASSWORD = "123456"
REAL_NAME = "测试老师甲"

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8")


def call(method, path, token=None, body=None):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(API + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        try:
            return json.loads(e.read().decode("utf-8"))
        except Exception:
            return {"code": e.code, "_http": e.code}


def db():
    return pymysql.connect(host="127.0.0.1", port=3306, user="root", password="root",
                           database="tutor_platform", charset="utf8mb4")


def show_state():
    conn = db()
    cur = conn.cursor()
    cur.execute("SELECT id,username,real_name,phone,role,status FROM user WHERE username=%s", (USERNAME,))
    u = cur.fetchall()
    print("user:", u)
    if u:
        cur.execute("SELECT id,user_id,subject_id,grade,price,status,introduce FROM tutor WHERE user_id=%s", (u[0][0],))
        print("tutor:", cur.fetchall())
    cur.execute("SELECT COUNT(*) FROM user")
    print("user_total:", cur.fetchone()[0])
    cur.execute("SELECT COUNT(*) FROM tutor")
    print("tutor_total:", cur.fetchone()[0])
    conn.close()


def prepare():
    r = call("POST", "/auth/register", body={
        "username": USERNAME, "phone": PHONE, "code": "123456",
        "password": PASSWORD, "realName": REAL_NAME, "role": 2,
    })
    print("register:", r)
    login = call("POST", "/auth/login", body={"username": USERNAME, "password": PASSWORD})
    print("login:", login.get("code"))
    if login.get("code") == 200:
        token = login["data"]["token"]
        mine = call("GET", "/tutors/mine", token=token)
        print("mine(before publish):", mine)
    show_state()


def audit():
    admin = call("POST", "/auth/login", body={"username": "admin", "password": "123456"})
    token = admin["data"]["token"]
    conn = db()
    cur = conn.cursor()
    cur.execute("SELECT t.id FROM tutor t JOIN user u ON u.id=t.user_id WHERE u.username=%s ORDER BY t.id DESC LIMIT 1", (USERNAME,))
    row = cur.fetchone()
    conn.close()
    if not row:
        print("no tutor row")
        return
    tid = row[0]
    r = call("PUT", f"/admin/tutors/{tid}/audit?pass=true", token=token)
    print("audit tutor", tid, "->", r)
    show_state()


def cleanup():
    conn = db()
    cur = conn.cursor()
    cur.execute("SELECT id FROM user WHERE username=%s", (USERNAME,))
    row = cur.fetchone()
    if row:
        uid = row[0]
        cur.execute("DELETE FROM tutor WHERE user_id=%s", (uid,))
        print("deleted tutor rows:", cur.rowcount)
        cur.execute("DELETE FROM user WHERE id=%s", (uid,))
        print("deleted user rows:", cur.rowcount)
    else:
        print("user not found")
    conn.commit()
    show_state()
    conn.close()


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "state"
    {"prepare": prepare, "state": show_state, "audit": audit, "cleanup": cleanup}[cmd]()
