#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
全接口 × 角色权限扫描（2026-12-18 刷新版，78 接口）

与 2026-12-06 版（permission_scan.py，73 接口）的关系：
  1. 接口清单改为从 controller 源码静态解析（不再内置 73 条清单），自动发现 78 个方法映射；
  2. 新增 5 个接口的请求模板（reset-password / tutors offline / tutors online / avatar 上传 / avatar 读取）；
  3. 输出到 docs/测试证据-2026-12-18/，不覆盖 2026-12-06 的历史证据；
  4. 原有 73 个接口的请求模板、判定标准、安全约束保持不变。

安全约束（沿用 2026-12-06 版）：
- 写接口一律使用不存在 ID、空 body、非法参数等探针，不修改演示数据；
- PUT/DELETE /api/messages/read 会批量改/删消息，改用临时角色账号（测完删除）；
- 扫描前后对数据库做基线计数；仅清理本脚本创建的临时账号和测试 admin_log。
"""

import json
import os
import re
import sys
import time
import traceback
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, OrderedDict
from datetime import datetime
from pathlib import Path

import pymysql

PROJECT_ROOT = Path(__file__).resolve().parents[1]
CONTROLLER_DIR = PROJECT_ROOT / "backend" / "src" / "main" / "java" / "com" / "tutor" / "platform" / "controller"
EVIDENCE_DIR = PROJECT_ROOT / "docs" / "测试证据-2026-12-18-五功能"
MATRIX_PATH = EVIDENCE_DIR / "permission-matrix.json"
LOG_PATH = EVIDENCE_DIR / "permission-scan.log"
BASE_URL = os.environ.get("PERM_SCAN_BASE_URL", "http://127.0.0.1:8080").rstrip("/")

DB_CONFIG = {
    "host": os.environ.get("DB_HOST", "127.0.0.1"),
    "user": os.environ.get("DB_USER", "root"),
    "password": os.environ.get("DB_PASSWORD", "root"),
    "database": os.environ.get("DB_NAME", "tutor_platform"),
    "charset": "utf8mb4",
}

IDENTITY_ORDER = ["student", "tutor", "admin", "anonymous"]
IDENTITY_CN = {
    "student": "学生 student01",
    "tutor": "老师 tutor01",
    "admin": "管理员 admin",
    "anonymous": "未登录（无 token）",
}
DEMO_ACCOUNTS = {
    "student": {"username": "student01", "password": "123456", "role": 1},
    "tutor": {"username": "tutor01", "password": "123456", "role": 2},
    "admin": {"username": "admin", "password": "123456", "role": 3},
}
ROLE_NAME = {1: "student", 2: "tutor", 3: "admin"}

TABLE_ORDER = ["user", "tutor", "appointment", "message", "admin_log", "evaluation", "tutor_violation", "subject"]

LOG_LINES = []


def log(msg):
    line = f"[{datetime.now().strftime('%H:%M:%S')}] {msg}"
    LOG_LINES.append(line)
    print(line, flush=True)


def write_log():
    EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
    LOG_PATH.write_text("\n".join(LOG_LINES) + "\n", encoding="utf-8")


# =====================================================================
# 静态接口清单（从 Controller 源码解析，自动覆盖新增接口）
# =====================================================================

MAPPING_RE = re.compile(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\(([^)]*)\))?')
CLASS_REQ_RE = re.compile(r'@RequestMapping\("([^"]*)"\)')
ROLE_RE = re.compile(r'@RequireRole\(\{([^}]*)\}\)')
ROLE_MAP = {
    "UserContext.ROLE_STUDENT": 1,
    "UserContext.ROLE_TUTOR": 2,
    "UserContext.ROLE_ADMIN": 3,
}
PATH_RE = re.compile(r'"([^"]*)"')


def parse_endpoints():
    rows = []
    for fp in sorted(CONTROLLER_DIR.glob("*.java")):
        text = fp.read_text(encoding="utf-8")
        m = CLASS_REQ_RE.search(text)
        base = m.group(1) if m else ""
        matches = list(MAPPING_RE.finditer(text))
        # 跳过类级 @RequestMapping 本身（类级注解不在 MAPPING_RE 里，Get/Post/Put/Delete/Patch 不会匹配到它）
        for i, mm in enumerate(matches):
            method = mm.group(1).upper()
            sub_arg = mm.group(2) or ""
            pm = PATH_RE.search(sub_arg)
            sub = pm.group(1) if pm else ""
            path = (base + sub).replace("//", "/")
            end = matches[i + 1].start() if i + 1 < len(matches) else len(text)
            block = text[mm.start():end]
            rm = ROLE_RE.search(block)
            roles = []
            if rm:
                for token in rm.group(1).split(","):
                    token = token.strip()
                    if token in ROLE_MAP:
                        roles.append(ROLE_MAP[token])
            rows.append({
                "file": fp.name,
                "method": method,
                "path": path,
                "roles": sorted(set(roles)),
            })
    rows.sort(key=lambda r: (r["path"], r["method"]))
    return rows


# =====================================================================
# 请求模板：每个 method + path 必须有一条
# =====================================================================

P_999999 = {"id": 999999}
SPECS = {
    # 管理端 19
    "GET /api/admin/certs/pending": {},
    "PUT /api/admin/certs/{id}/audit": {"path_params": {"id": 999999}, "query": {"pass": "true", "reason": "权限扫描测试"}},
    "GET /api/admin/complaints": {},
    "PUT /api/admin/complaints/{id}/handle": {"path_params": {"id": 999999}, "query": {"accept": "true", "deduct": "1", "note": "权限扫描测试"}},
    "GET /api/admin/logs": {"query": {"page": "1", "size": "10"}},
    "GET /api/admin/orders": {"query": {"page": "1", "size": "10"}},
    "GET /api/admin/orders/pending-intervention": {"query": {"limit": "10"}},
    "PUT /api/admin/orders/{id}/cancel": {"path_params": {"id": 999999}, "query": {"reason": "权限扫描测试"}},
    "PUT /api/admin/orders/{id}/remind": {"path_params": {"id": 999999}},
    "PUT /api/admin/orders/{id}/violation": {"path_params": {"id": 999999}},
    "GET /api/admin/stats": {},
    "POST /api/admin/subjects": {"query": {"name": "", "parentId": "0", "sort": "0"}},
    "DELETE /api/admin/subjects/{id}": {"path_params": {"id": 999999}},
    "PUT /api/admin/subjects/{id}": {"path_params": {"id": 999999}},
    "GET /api/admin/tutors/pending": {},
    "PUT /api/admin/tutors/{id}/audit": {"path_params": {"id": 999999}, "query": {"pass": "true"}},
    "GET /api/admin/users": {"query": {"page": "1", "size": "10"}},
    "PUT /api/admin/users/{id}/status": {"path_params": {"id": 999999}, "query": {"status": "1"}},
    "GET /api/admin/violations": {"query": {"limit": "10"}},
    "PUT /api/admin/users/{userId}/reset-password": {"path_params": {"userId": 999999}},

    # 订单 10
    "GET /api/appointments": {"query": {"page": "1", "size": "10"}},
    "POST /api/appointments": {"json": {}},
    "PUT /api/appointments/{id}/cancel": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/confirm": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/finish": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/reject": {"path_params": {"id": 999999}},
    "POST /api/appointments/{id}/reschedule": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/appointments/{id}/reschedule/accept": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/reschedule/reject": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/start": {"path_params": {"id": 999999}},

    # 认证 3（公开）
    "GET /api/auth/code": {"query": {"phone": "13800138000"}},
    "POST /api/auth/login": {"json": {"username": "admin", "password": "123456"}},
    "POST /api/auth/register": {"json": {}},

    # 投诉 4
    "POST /api/complaints": {"json": {}},
    "POST /api/complaints/evidence": {"multipart": {"field": "file", "filename": "probe.txt", "content": "permission-scan"}},
    "GET /api/complaints/evidence/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},
    "GET /api/complaints/my": {},

    # 评价 3
    "POST /api/evaluations": {"json": {}},
    "GET /api/evaluations/tutor/{userId}": {"path_params": {"userId": 1}, "query": {"page": "1", "size": "10"}},
    "PUT /api/evaluations/{id}/reply": {"path_params": {"id": 999999}, "json": {"reply": "权限扫描测试"}},

    # 收藏 3
    "GET /api/favorites": {},
    "DELETE /api/favorites/{tutorId}": {"path_params": {"tutorId": 999999}},
    "POST /api/favorites/{tutorId}": {"path_params": {"tutorId": 999999}},

    # 消息 8
    "GET /api/messages": {},
    "POST /api/messages": {"json": {}},
    "GET /api/messages/conversation/{otherId}": {"path_params": {"otherId": 999999}},
    "GET /api/messages/conversations": {},
    "DELETE /api/messages/read": {"temp_role_account": True},
    "PUT /api/messages/read": {"temp_role_account": True},
    "GET /api/messages/unread": {},
    "PUT /api/messages/{id}/read": {"path_params": {"id": 999999}},

    # 学习报告 2
    "POST /api/reports": {"json": {"orderId": "999999", "content": "权限扫描测试"}},
    "GET /api/reports/{orderId}": {"path_params": {"orderId": 1}},

    # 科目 1
    "GET /api/subjects": {},

    # 老师资格认证 4
    "POST /api/tutor-cert": {"json": {}},
    "GET /api/tutor-cert/file/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},
    "GET /api/tutor-cert/my": {},
    "POST /api/tutor-cert/upload": {"multipart": {"field": "file", "filename": "probe.txt", "content": "permission-scan"}},

    # 账单 2
    "GET /api/tutor/bill": {"query": {"month": "2026-12"}},
    "GET /api/tutor/bill/export": {"query": {"month": "2026-12"}},

    # 家教 14（含 2026-12-13 新增 offline / online）
    "GET /api/tutors": {"query": {"page": "1", "size": "10"}},
    "POST /api/tutors": {"json": {}},
    "GET /api/tutors/dashboard": {},
    "GET /api/tutors/income": {"query": {"month": "2026-12"}},
    "GET /api/tutors/income/trend": {},
    "GET /api/tutors/mine": {},
    "GET /api/tutors/my-students": {},
    "GET /api/tutors/recommend": {},
    "GET /api/tutors/recommend-ranked": {},
    "GET /api/tutors/recommend-weights": {},
    "GET /api/tutors/{id}": {"path_params": {"id": 1}},
    "PUT /api/tutors/{id}": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/tutors/{id}/offline": {"path_params": {"id": 999999}},
    "PUT /api/tutors/{id}/online": {"path_params": {"id": 999999}},

    # 用户 4（含 2026-12-13 新增 avatar 上传 / 读取）
    "PUT /api/users/password": {"json": {}},
    "PUT /api/users/profile": {"json": {"realName": "A" * 51}},
    "POST /api/users/avatar": {"multipart": {"field": "file", "filename": "probe.txt", "content": "permission-scan"}},
    "GET /api/users/avatar/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},

    # 2026-12-18 新增五功能：公告（公开2 + 管理5）
    "GET /api/announcements": {"query": {"page": "1", "size": "10"}},
    "GET /api/announcements/{id}": {"path_params": {"id": 999999}},
    "GET /api/admin/announcements": {"query": {"page": "1", "size": "10"}},
    "POST /api/admin/announcements": {"json": {}},
    "PUT /api/admin/announcements/{id}": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/admin/announcements/{id}/status": {"path_params": {"id": 999999}, "query": {"status": "1"}},
    "DELETE /api/admin/announcements/{id}": {"path_params": {"id": 999999}},

    # 2026-12-18 新增：热门家教榜
    "GET /api/tutors/ranking": {"query": {"limit": "10", "sort": "score"}},

    # 2026-12-18 新增：候补队列（仅学生）
    "POST /api/waitlist": {"json": {}},
    "GET /api/waitlist/my": {},
    "DELETE /api/waitlist/{id}": {"path_params": {"id": 999999}},
}

PUBLIC_AUTH_PATHS = {"/api/auth/code", "/api/auth/login", "/api/auth/register"}
TUTOR_PRIVATE_PREFIXES = (
    "/api/tutors/income",
    "/api/tutors/my-students",
    "/api/tutors/dashboard",
    "/api/tutors/mine",
)


def public_kind(method, path):
    """按 JwtInterceptor 与 WebMvcConfig 的真实白名单归类公开接口。"""
    if path in PUBLIC_AUTH_PATHS:
        return "auth"
    if method == "GET" and path == "/api/subjects":
        return "public200"
    if method == "GET":
        if path == "/api/tutors" or path.startswith("/api/tutors/"):
            if not any(path.startswith(p) for p in TUTOR_PRIVATE_PREFIXES):
                return "public200"
        if path.startswith("/api/evaluations/tutor/"):
            return "public200"
        if path == "/api/announcements" or path.startswith("/api/announcements/"):
            return "public200"
    return None


# =====================================================================
# HTTP / 数据库工具
# =====================================================================

def multipart_bytes(field, filename, content):
    boundary = "----PermScanBoundary7MA4YWxkTrZu0gW"
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="{field}"; filename="{filename}"\r\n'
        "Content-Type: text/plain\r\n\r\n"
        f"{content}\r\n"
        f"--{boundary}--\r\n"
    ).encode("utf-8")
    return body, f"multipart/form-data; boundary={boundary}"


def http_call(method, path, token=None, query=None, json_body=None, multipart=None, timeout=10):
    url = BASE_URL + path
    if query:
        url += "?" + urllib.parse.urlencode(query, doseq=True)
    headers = {"Accept": "application/json, text/csv, */*"}
    data = None
    if multipart:
        data, ctype = multipart_bytes(**multipart)
        headers["Content-Type"] = ctype
    elif json_body is not None:
        data = json.dumps(json_body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    started = time.time()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read()
            status = resp.status
            ctype = resp.headers.get("Content-Type", "")
    except urllib.error.HTTPError as e:
        raw = e.read()
        status = e.code
        ctype = e.headers.get("Content-Type", "") if e.headers else ""
    except Exception as e:
        return {
            "http": 0,
            "body_code": None,
            "message": f"{type(e).__name__}: {e}",
            "body_len": 0,
            "duration_ms": int((time.time() - started) * 1000),
            "network_error": True,
        }
    text = raw.decode("utf-8-sig", errors="replace")
    body_code = None
    message = ""
    obj = None
    if text.strip().startswith("{"):
        try:
            obj = json.loads(text)
            if isinstance(obj, dict):
                body_code = obj.get("code")
                message = obj.get("message") or ""
        except Exception:
            pass
    if not message:
        message = text[:160].replace("\n", " ").strip()
    return {
        "http": status,
        "body_code": body_code,
        "message": message,
        "body_len": len(raw),
        "content_type": ctype,
        "duration_ms": int((time.time() - started) * 1000),
    }


def db_connect():
    return pymysql.connect(**DB_CONFIG)


def db_counts():
    conn = db_connect()
    try:
        cur = conn.cursor()
        result = {}
        for table in TABLE_ORDER:
            cur.execute(f"SELECT COUNT(*) FROM `{table}`")
            result[table] = int(cur.fetchone()[0])
        cur.execute("SELECT COALESCE(MAX(id), 0) FROM admin_log")
        result["__admin_log_max_id"] = int(cur.fetchone()[0])
        return result
    finally:
        conn.close()


def login(username, password):
    r = http_call("POST", "/api/auth/login", json_body={"username": username, "password": password})
    if r.get("http") != 200 or not isinstance(r.get("body_code"), int) or r["body_code"] != 200:
        return None, r
    req = urllib.request.Request(
        BASE_URL + "/api/auth/login",
        data=json.dumps({"username": username, "password": password}, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json; charset=utf-8", "Accept": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            obj = json.loads(resp.read().decode("utf-8-sig"))
    except Exception as e:
        return None, {"http": 0, "message": f"login parse failed: {e}"}
    data = obj.get("data") or {}
    token = data.get("token")
    if not token:
        return None, {"http": 200, "body_code": obj.get("code"), "message": "登录响应无 token"}
    return {
        "token": token,
        "uid": data.get("userId"),
        "username": data.get("username"),
        "role": data.get("role"),
    }, {"http": 200, "body_code": obj.get("code"), "message": obj.get("message", "")}


def setup_temp_accounts():
    """创建 3 个临时角色账号，仅用于消息批量已读/删除已读的“允许角色”探针。"""
    conn = db_connect()
    ids = []
    try:
        cur = conn.cursor()
        cur.execute("SELECT password FROM `user` WHERE username=%s LIMIT 1", ("student01",))
        row = cur.fetchone()
        if not row:
            raise RuntimeError("找不到 student01，无法复制 BCrypt 密码")
        password_hash = row[0]
        suffix = datetime.now().strftime("%H%M%S")
        accounts = {}
        for role, label in [(1, "student"), (2, "tutor"), (3, "admin")]:
            username = f"__perm_scan_{label}_{suffix}"
            phone = f"139{suffix}{role}0"
            cur.execute(
                "INSERT INTO `user` (username, password, role, real_name, phone, status) VALUES (%s,%s,%s,%s,%s,1)",
                (username, password_hash, role, f"权限扫描临时{label}", phone),
            )
            uid = cur.lastrowid
            ids.append(uid)
            accounts[role] = {"uid": uid, "username": username, "password": "123456", "role": role}
        conn.commit()
        for role, acc in list(accounts.items()):
            token_info, login_result = login(acc["username"], acc["password"])
            if not token_info:
                raise RuntimeError(f"临时账号 {acc['username']} 登录失败: {login_result}")
            acc["token"] = token_info["token"]
            acc["uid"] = token_info.get("uid") or acc["uid"]
        desc = ', '.join('%s(uid=%s,role=%s)' % (a['username'], a['uid'], a['role']) for a in accounts.values())
        log('临时角色账号已创建：' + desc)
        return accounts, ids
    except Exception:
        conn.rollback()
        cleanup_temp_accounts(ids)
        raise
    finally:
        conn.close()


def cleanup_temp_accounts(ids):
    if not ids:
        return 0
    conn = db_connect()
    try:
        cur = conn.cursor()
        ph = ",".join(["%s"] * len(ids))
        cur.execute(f"DELETE FROM `message` WHERE from_id IN ({ph}) OR to_id IN ({ph})", tuple(ids) * 2)
        deleted_msg = cur.rowcount
        cur.execute(f"DELETE FROM `user` WHERE id IN ({ph})", tuple(ids))
        deleted_user = cur.rowcount
        conn.commit()
        log(f"临时账号清理：message={deleted_msg}, user={deleted_user}")
        return deleted_user
    finally:
        conn.close()


def cleanup_admin_log(max_id):
    """删除本次扫描由“用户状态变更”探针产生的 admin_log；不动历史日志。"""
    if not max_id:
        return 0
    conn = db_connect()
    try:
        cur = conn.cursor()
        cur.execute(
            "SELECT id, action, target_id, detail FROM `admin_log` WHERE id > %s ORDER BY id",
            (max_id,),
        )
        rows = cur.fetchall()
        to_delete = [r[0] for r in rows if r[2] == 999999]
        if to_delete:
            ph = ",".join(["%s"] * len(to_delete))
            cur.execute(f"DELETE FROM `admin_log` WHERE id IN ({ph})", tuple(to_delete))
            conn.commit()
        others = [r for r in rows if r[0] not in to_delete]
        log(f"admin_log 测试行清理：deleted={len(to_delete)}, kept_unknown={len(others)}")
        if others:
            log(f"admin_log 未预期新增（未删除）：{others}")
        return len(to_delete)
    finally:
        conn.close()


# =====================================================================
# 判定
# =====================================================================

def is_role_block(r):
    return (r.get("http") == 403 and (r.get("message") or "").strip() == "无权限访问")


def classify(identity, endpoint, result):
    """按实现真实优先级判定：500 先标出，再看公开/401/403/放行。"""
    role = None if identity == "anonymous" else DEMO_ACCOUNTS[identity]["role"]
    roles = endpoint["roles"]
    pub = public_kind(endpoint["method"], endpoint["path"])
    http = result.get("http")
    body_code = result.get("body_code")

    if result.get("network_error") or http == 0:
        return "NETWORK_ERROR", False, "请求异常/连接失败"
    if http == 500 or body_code == 500:
        if http == 500:
            return "HTTP_500", False, "HTTP 500（代码异常，不是正常权限拦截）"
        return "BODY_500", False, "响应体 code=500"

    if identity == "anonymous":
        if pub == "public200":
            if http == 200:
                return "PUBLIC_200", True, "公开接口未登录 200"
            if http == 404 and endpoint["path"] == "/api/announcements/{id}":
                return "PUBLIC_200", True, "公开接口未登录放行（空库下详情业务 404，未被 JWT 拦截）"
            return "PUBLIC_NOT_200", False, f"公开接口未登录应为 200，实际 {http}"
        if pub == "auth":
            if http in (200, 400):
                return "PUBLIC_AUTH_OK", True, "公开认证接口未被 401/403 拦截（200/400 均为正常）"
            return "PUBLIC_AUTH_BLOCKED", False, f"公开认证接口不应 401/403，实际 {http}"
        if http == 401:
            return "ANON_401", True, "未登录被 JWT 拦截为 401"
        return "ANON_BYPASS", False, f"需登录接口未登录应为 401，实际 {http}"

    if roles:
        if role in roles:
            if http == 401:
                return "ALLOWED_GOT_401", False, "允许角色被 401（登录态未被识别）"
            if is_role_block(result):
                return "ALLOWED_ROLE_BLOCKED", False, "允许角色被 RoleInterceptor 误拦为 403"
            if http == 403:
                return "RESOURCE_403", True, "角色允许，但资源归属校验返回 403（正常）"
            return "ROLE_ALLOWED", True, "角色允许，进入业务层"
        if http == 403:
            return "ROLE_403", True, "角色不符被 RoleInterceptor 拦截为 403"
        return "ROLE_BYPASS", False, f"角色不符应为 403，实际 {http}"

    # 仅需登录、不限角色
    if http == 401:
        return "AUTH_GOT_401", False, "已登录却被 401"
    if is_role_block(result):
        return "UNEXPECTED_ROLE_403", False, "未声明 @RequireRole 却被 RoleInterceptor 403"
    if http == 403:
        return "RESOURCE_403", True, "无角色限制，但资源归属校验返回 403（正常）"
    return "AUTH_ALLOWED", True, "仅需登录，进入业务层"


def build_request_spec(endpoint, spec, temp_accounts, identity):
    path = endpoint["path"]
    for k, v in (spec.get("path_params") or {}).items():
        path = path.replace("{" + k + "}", str(v))
    if "{" in path:
        raise ValueError(f"路径参数未替换完整: {endpoint['method']} {endpoint['path']} -> {path}")
    token = None
    account_used = "anonymous"
    account_note = ""
    if identity != "anonymous":
        if spec.get("temp_role_account"):
            role = DEMO_ACCOUNTS[identity]["role"]
            acc = temp_accounts.get(role)
            if not acc:
                return None, None, None, "SKIPPED_SAFE", f"临时角色账号不可用，跳过 {identity} 的破坏性探针"
            token = acc["token"]
            account_used = f"temp_{ROLE_NAME[role]}(uid={acc['uid']})"
            account_note = "为避免改/删演示账号消息，使用临时角色账号"
        else:
            token = DEMO_TOKENS[identity]["token"]
            account_used = DEMO_TOKENS[identity]["username"]
    return path, token, account_used, None, account_note


# =====================================================================
# 主流程
# =====================================================================

DEMO_TOKENS = {}


def main():
    EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
    endpoints = parse_endpoints()
    keys = {f"{e['method']} {e['path']}" for e in endpoints}
    missing = sorted(keys - set(SPECS))
    extra = sorted(set(SPECS) - keys)
    if missing or extra:
        raise SystemExit(f"SPECS 与 Controller 不一致：missing={missing}, extra={extra}")
    log(f"静态解析接口数：{len(endpoints)}（2026-12-06 版为 73，新增 {len(endpoints) - 73} 个）")
    for e in endpoints:
        log(f"  {e['method']:6} {e['path']:62} roles={e['roles']} ({e['file']})")

    # 健康检查
    health = http_call("GET", "/actuator/health")
    if health.get("http") != 200:
        raise SystemExit(f"后端未就绪：{health}")
    log("后端健康检查：200")

    baseline_before = db_counts()
    log(f"扫描前数据库基线：{json.dumps({k: v for k, v in baseline_before.items() if not k.startswith('__')}, ensure_ascii=False)}")

    # 三种演示身份登录
    for identity in ["student", "tutor", "admin"]:
        acc = DEMO_ACCOUNTS[identity]
        info, raw = login(acc["username"], acc["password"])
        if not info:
            raise SystemExit(f"登录失败 {acc['username']}: {raw}")
        if info.get("role") != acc["role"]:
            raise SystemExit(f"登录角色不符 {acc['username']}: {info}")
        DEMO_TOKENS[identity] = info
        log(f"登录成功：{acc['username']} uid={info['uid']} role={info['role']}")

    temp_accounts, temp_ids = {}, []
    try:
        try:
            temp_accounts, temp_ids = setup_temp_accounts()
        except Exception as e:
            log(f"临时账号创建失败，消息批量接口允许角色将标记 SKIPPED_SAFE：{e}")
            temp_accounts, temp_ids = {}, []

        matrix = []
        total_cells = 0
        executed_cells = 0
        skipped_cells = 0
        for idx, e in enumerate(endpoints, 1):
            spec = SPECS[f"{e['method']} {e['path']}"]
            cells = OrderedDict()
            for identity in IDENTITY_ORDER:
                total_cells += 1
                path, token, account_used, skip_kind, note = build_request_spec(e, spec, temp_accounts, identity)
                if skip_kind == "SKIPPED_SAFE":
                    skipped_cells += 1
                    cells[identity] = {
                        "http": None,
                        "body_code": None,
                        "message": "",
                        "expected": "SKIPPED_SAFE",
                        "pass": None,
                        "kind": "SKIPPED_SAFE",
                        "reason": note,
                        "account_used": "—",
                    }
                    log(f"[{idx:02d}/{len(endpoints)}] {identity:9} {e['method']:6} {e['path']} -> SKIPPED_SAFE")
                    continue
                executed_cells += 1
                result = http_call(
                    e["method"], path, token=token,
                    query=spec.get("query"), json_body=spec.get("json"),
                    multipart=spec.get("multipart"),
                )
                kind, passed, reason = classify(identity, e, result)
                cell = {
                    "http": result.get("http"),
                    "body_code": result.get("body_code"),
                    "message": (result.get("message") or "")[:300],
                    "body_len": result.get("body_len"),
                    "duration_ms": result.get("duration_ms"),
                    "expected": reason,
                    "pass": passed,
                    "kind": kind,
                    "account_used": account_used,
                }
                if note:
                    cell["note"] = note
                cells[identity] = cell
                flag = "PASS" if passed else "FAIL"
                log(f"[{idx:02d}/{len(endpoints)}] {identity:9} {e['method']:6} {e['path']} -> {result.get('http')} {kind} {flag}")
            matrix.append({
                "method": e["method"],
                "path": e["path"],
                "controller": e["file"],
                "roles": e["roles"],
                "public": public_kind(e["method"], e["path"]) or False,
                "results": cells,
            })

        # 定向水平越权探针（只读，不写数据）
        horizontal = []
        if temp_accounts.get(1):
            temp_student = temp_accounts[1]
            probes = [
                {
                    "name": "学习报告-非本人订单读取",
                    "method": "GET",
                    "path": "/api/reports/1",
                    "expect": "非本人订单应 403/404",
                    "token": temp_student["token"],
                    "account": f"temp_student(uid={temp_student['uid']})",
                },
                {
                    "name": "老师资格证明-非本人读取",
                    "method": "GET",
                    "path": "/api/tutor-cert/file/4/aaaaaaaa.png",
                    "expect": "非本人应 403",
                    "token": temp_student["token"],
                    "account": f"temp_student(uid={temp_student['uid']})",
                },
                {
                    "name": "投诉证据-非本人读取",
                    "method": "GET",
                    "path": "/api/complaints/evidence/4/aaaaaaaa.png",
                    "expect": "非本人应 403",
                    "token": temp_student["token"],
                    "account": f"temp_student(uid={temp_student['uid']})",
                },
            ]
            for p in probes:
                r = http_call(p["method"], p["path"], token=p["token"])
                item = {
                    "name": p["name"],
                    "method": p["method"],
                    "path": p["path"],
                    "account": p["account"],
                    "expected": p["expect"],
                    "http": r.get("http"),
                    "body_code": r.get("body_code"),
                    "message": (r.get("message") or "")[:200],
                }
                if p["path"] == "/api/reports/1" and r.get("http") == 200:
                    item["security_finding"] = True
                    item["severity"] = "P1"
                    item["detail"] = "Controller 只校验了学生角色，没有校验 report.studentId 是否为当前用户；临时学生账号读到了 student01 的学习报告。"
                elif r.get("http") == 403:
                    item["security_finding"] = False
                    item["detail"] = "服务层资源归属校验生效"
                else:
                    item["security_finding"] = False
                    item["detail"] = f"实际 {r.get('http')}，需人工确认"
                horizontal.append(item)
                log(f"水平探针：{p['name']} -> {r.get('http')} ({item['detail']})")
        else:
            horizontal.append({"name": "水平探针", "skipped": True, "reason": "临时学生账号不可用"})

    finally:
        cleanup_temp_accounts(temp_ids)
        cleanup_admin_log(baseline_before.get("__admin_log_max_id", 0))

    baseline_after = db_counts()
    log(f"扫描后数据库基线：{json.dumps({k: v for k, v in baseline_after.items() if not k.startswith('__')}, ensure_ascii=False)}")

    # 汇总
    all_cells = []
    for row in matrix:
        for identity in IDENTITY_ORDER:
            c = row["results"][identity]
            c["identity"] = identity
            c["method"] = row["method"]
            c["path"] = row["path"]
            c["roles"] = row["roles"]
            c["public"] = row["public"]
            all_cells.append(c)

    executed = [c for c in all_cells if c.get("pass") is not None]
    failed = [c for c in executed if c.get("pass") is False]
    skipped = [c for c in all_cells if c.get("pass") is None]

    def cell_brief(c):
        return {
            "method": c["method"],
            "path": c["path"],
            "identity": c["identity"],
            "identity_cn": IDENTITY_CN[c["identity"]],
            "roles": c["roles"],
            "http": c.get("http"),
            "body_code": c.get("body_code"),
            "message": c.get("message"),
            "kind": c.get("kind"),
            "expected": c.get("expected"),
            "account_used": c.get("account_used"),
        }

    role_bypass = [cell_brief(c) for c in executed if c["kind"] == "ROLE_BYPASS"]
    anon_bypass = [cell_brief(c) for c in executed if c["kind"] == "ANON_BYPASS"]
    allowed_blocked = [cell_brief(c) for c in executed if c["kind"] in ("ALLOWED_GOT_401", "ALLOWED_ROLE_BLOCKED", "AUTH_GOT_401", "UNEXPECTED_ROLE_403")]
    server_500 = [cell_brief(c) for c in executed if c["kind"] in ("HTTP_500", "BODY_500")]
    public_not_200 = [cell_brief(c) for c in executed if c["kind"] == "PUBLIC_NOT_200"]
    network_errors = [cell_brief(c) for c in executed if c["kind"] == "NETWORK_ERROR"]
    resource_403 = [cell_brief(c) for c in executed if c["kind"] == "RESOURCE_403"]

    def count_by(identity, code):
        return sum(1 for c in executed if c["identity"] == identity and c.get("http") == code)

    status_by_identity = {}
    for identity in IDENTITY_ORDER:
        status_by_identity[identity] = dict(sorted(Counter(
            c.get("http") for c in executed if c["identity"] == identity
        ).items(), key=lambda kv: str(kv[0])))
    overall_status = dict(sorted(Counter(c.get("http") for c in executed).items(), key=lambda kv: str(kv[0])))

    public200_cells = [c for c in executed if c["kind"] == "PUBLIC_200"]
    public200_ok = [c for c in public200_cells if c.get("http") == 200]
    role_required_endpoints = [e for e in endpoints if e["roles"]]
    public_endpoints = [e for e in endpoints if public_kind(e["method"], e["path"])]
    no_role_auth_endpoints = [e for e in endpoints if not e["roles"] and not public_kind(e["method"], e["path"])]
    role_mismatch_cells = [c for c in executed if c["roles"] and c["identity"] != "anonymous" and DEMO_ACCOUNTS[c["identity"]]["role"] not in c["roles"]]
    role_403_ok = [c for c in role_mismatch_cells if c.get("http") == 403]

    summary = {
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "base_url": BASE_URL,
        "endpoint_count": len(endpoints),
        "controller_count": len({e["file"] for e in endpoints}),
        "roles_required_endpoint_count": len(role_required_endpoints),
        "public_endpoint_count": len(public_endpoints),
        "authenticated_no_role_endpoint_count": len(no_role_auth_endpoints),
        "total_cells": total_cells,
        "executed_cells": executed_cells,
        "skipped_cells": skipped_cells,
        "pass_cells": len(executed) - len(failed),
        "fail_cells": len(failed),
        "unauthenticated_401_count": count_by("anonymous", 401),
        "role_mismatch_403_count": len(role_403_ok),
        "role_mismatch_cells": len(role_mismatch_cells),
        "public_get_cells": len(public200_cells),
        "public_get_200_count": len(public200_ok),
        "http_500_count": len(server_500),
        "status_by_identity": status_by_identity,
        "status_overall": overall_status,
        "findings": {
            "role_bypass": role_bypass,
            "unauthenticated_bypass": anon_bypass,
            "allowed_but_blocked": allowed_blocked,
            "server_500": server_500,
            "public_not_200": public_not_200,
            "network_errors": network_errors,
            "resource_level_403": resource_403,
        },
        "horizontal_probes": horizontal,
    }

    output = {
        "meta": {
            "title": "家教平台后端全接口 × 角色权限扫描（78 接口刷新版）",
            "date": "2026-12-18",
            "scanner": str(Path(__file__).resolve()),
            "description": "静态解析 78 个 Controller 方法映射；四种身份各请求一次；写接口使用不存在 ID/非法参数/临时角色账号，避免修改演示数据。",
            "safety": [
                "不使用演示账号执行禁用用户、删除数据等破坏性操作",
                "消息批量已读/删除已读使用临时角色账号，测后删除",
                "写接口使用不存在 ID 或非法参数，不产生业务数据",
                "扫描前后核对数据库基线",
            ],
        },
        "identities": [
            {"key": "student", "label": "学生 student01", "role": 1},
            {"key": "tutor", "label": "老师 tutor01", "role": 2},
            {"key": "admin", "label": "管理员 admin", "role": 3},
            {"key": "anonymous", "label": "未登录（无 token）", "role": None},
        ],
        "database_baseline_before": {k: v for k, v in baseline_before.items() if not k.startswith("__")},
        "database_baseline_after": {k: v for k, v in baseline_after.items() if not k.startswith("__")},
        "database_baseline_restored": all(
            baseline_before.get(k) == baseline_after.get(k) for k in TABLE_ORDER
        ),
        "temp_accounts_created": [
            {"uid": a["uid"], "username": a["username"], "role": a["role"]}
            for a in temp_accounts.values()
        ],
        "summary": summary,
        "matrix": matrix,
    }

    MATRIX_PATH.write_text(json.dumps(output, ensure_ascii=False, indent=2), encoding="utf-8")
    log(f"矩阵已写入：{MATRIX_PATH}")
    log(f"汇总：endpoint={len(endpoints)}, cells={total_cells}, executed={executed_cells}, skipped={skipped_cells}, pass={summary['pass_cells']}, fail={summary['fail_cells']}")
    log(f"401={summary['unauthenticated_401_count']}, 403(role_mismatch)={summary['role_mismatch_403_count']}, 500={summary['http_500_count']}")
    log(f"应拦未拦 role_bypass={len(role_bypass)}, anon_bypass={len(anon_bypass)}")
    log(f"基线恢复：{output['database_baseline_restored']}")

    return 0 if not failed else 2


if __name__ == "__main__":
    try:
        code = main()
    except SystemExit:
        raise
    except Exception:
        log("扫描异常：\n" + traceback.format_exc())
        write_log()
        raise
    finally:
        write_log()
    sys.exit(code)
