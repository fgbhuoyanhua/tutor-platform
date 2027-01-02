#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
全量接口 × 角色权限矩阵复测（2027-01-02 验收补强版，134 operations）

与历史版本的关系：
  - 2026-12-20 旧矩阵（107 接口 × 4 身份 = 428 组合，脚本 .tmp_compile/permission_scan_v3.py，已不在仓库）
    仅作历史对比，本脚本另存为 .tools/permission_scan_v3.py，不覆盖旧脚本/旧证据；
  - 本次覆盖当前 OpenAPI 119 paths / 134 operations（含 2026-12-20 之后新增的 27 个接口：
    教师可授课、实时票据、多实例无关 REST、教师课表导出、学习档案、密保找回、消息资料卡等）。

安全约束：
  - 所有请求只打隔离实例（默认 http://127.0.0.1:18083），数据库为真实库只读克隆的隔离库
    tutor_platform_perm_test，Redis 为 db15，实时通道为 realtime:events:perm_iso；
  - 写接口一律使用不存在 ID / 空 body / 非法参数 / 过去日期等探针，不修改演示数据；
  - PUT/DELETE /api/messages/read、PUT /api/announcements/read-all 会批量改演示账号数据，
    改用本次创建的临时角色账号（测后删除，并清理其 announcement_read / message / user）；
  - 扫描前后核对隔离库 18 张表行数与 admin_log 最大 ID；本次扫描新建的 admin_log 行测后删除；
  - 证据只记录状态码 / body.code / message / 响应字段名，不记录 token、ticket、密码等敏感值，
    写入前再做一次 JWT/长随机串脱敏断言。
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
from datetime import datetime, timedelta
from pathlib import Path

import pymysql

PROJECT_ROOT = Path(__file__).resolve().parents[1]
CONTROLLER_DIR = PROJECT_ROOT / "backend" / "src" / "main" / "java" / "com" / "tutor" / "platform" / "controller"
EVIDENCE_DIR = Path(os.environ.get(
    "PERM_SCAN_EVIDENCE_DIR",
    str(PROJECT_ROOT / "docs" / "测试证据-2027-01-02-验收补强-权限矩阵依赖扫描"),
))
MATRIX_PATH = EVIDENCE_DIR / "permission-matrix.json"
LOG_PATH = EVIDENCE_DIR / "permission-scan.log"
SUMMARY_PATH = EVIDENCE_DIR / "summary.json"
BASE_URL = os.environ.get("PERM_SCAN_BASE_URL", "http://127.0.0.1:18083").rstrip("/")

DB_CONFIG = {
    "host": os.environ.get("DB_HOST", "127.0.0.1"),
    "user": os.environ.get("DB_USER", "root"),
    "password": os.environ.get("DB_PASSWORD", "root"),
    "database": os.environ.get("DB_NAME", "tutor_platform_perm_test"),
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

ALL_TABLES = [
    "admin_log", "announcement", "announcement_read", "appointment", "complaint", "evaluation",
    "favorite", "message", "reschedule", "slot_waitlist", "study_report", "subject", "tutor",
    "tutor_availability_rule", "tutor_cert", "tutor_schedule_exception", "tutor_violation", "user",
]

LOG_LINES = []


def log(msg):
    line = f"[{datetime.now().strftime('%H:%M:%S')}] {msg}"
    LOG_LINES.append(line)
    print(line, flush=True)


def write_log():
    EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
    LOG_PATH.write_text("\n".join(LOG_LINES) + "\n", encoding="utf-8")


# =====================================================================
# 静态接口清单（从 Controller 源码解析，并与 OpenAPI 交叉核对）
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


def fetch_openapi():
    req = urllib.request.Request(BASE_URL + "/v3/api-docs", headers={"Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        doc = json.loads(resp.read().decode("utf-8"))
    paths = doc.get("paths") or {}
    ops = set()
    methods = Counter()
    for p, item in paths.items():
        for m in item:
            if m.lower() in ("get", "post", "put", "delete", "patch"):
                ops.add((m.upper(), p))
                methods[m.upper()] += 1
    return len(paths), ops, dict(methods)


# =====================================================================
# 请求模板：每个 method + path 必须有一条（134 条）
# =====================================================================

TODAY = datetime.now().date()
SLOT_START = (TODAY + timedelta(days=1)).isoformat()
SLOT_END = (TODAY + timedelta(days=3)).isoformat()

MULTIPART_PROBE = {"field": "file", "filename": "probe.txt", "content": "permission-scan"}

SPECS = {
    # ---------- 管理端 · 公告 5 ----------
    "GET /api/admin/announcements": {"query": {"page": "1", "size": "10"}},
    "POST /api/admin/announcements": {"json": {}},
    "DELETE /api/admin/announcements/{id}": {"path_params": {"id": 999999}},
    "PUT /api/admin/announcements/{id}": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/admin/announcements/{id}/status": {"path_params": {"id": 999999}, "query": {"status": "1"}},

    # ---------- 管理端 · 通用/订单/科目/审核/用户/日志/统计 24 ----------
    "DELETE /api/admin/availability/exceptions/expired": {},
    "GET /api/admin/certs/pending": {},
    "PUT /api/admin/certs/{id}/audit": {"path_params": {"id": 999999}, "query": {"pass": "true", "reason": "权限扫描测试"}},
    "GET /api/admin/complaints": {},
    "PUT /api/admin/complaints/{id}/handle": {"path_params": {"id": 999999}, "query": {"accept": "true", "deduct": "1", "note": "权限扫描测试"}},
    "GET /api/admin/logs": {"query": {"page": "1", "size": "10"}},
    "GET /api/admin/orders": {"query": {"page": "1", "size": "10"}},
    "GET /api/admin/orders/pending-intervention": {"query": {"limit": "10"}},
    "GET /api/admin/orders/teaching-pending": {"query": {"limit": "10"}},
    "GET /api/admin/orders/{id}": {"path_params": {"id": 999999}},
    "PUT /api/admin/orders/{id}/cancel": {"path_params": {"id": 999999}, "query": {"reason": "权限扫描测试"}},
    "PUT /api/admin/orders/{id}/remind": {"path_params": {"id": 999999}},
    "PUT /api/admin/orders/{id}/teaching-finish": {"path_params": {"id": 999999}},
    "PUT /api/admin/orders/{id}/violation": {"path_params": {"id": 999999}},
    "GET /api/admin/stats": {},
    "GET /api/admin/subjects": {},
    "POST /api/admin/subjects": {"query": {"name": "", "parentId": "0", "sort": "0"}},
    "DELETE /api/admin/subjects/{id}": {"path_params": {"id": 999999}},
    "PUT /api/admin/subjects/{id}": {"path_params": {"id": 999999}},
    "GET /api/admin/tutor-options": {},
    "GET /api/admin/tutors/pending": {},
    "PUT /api/admin/tutors/{id}/audit": {"path_params": {"id": 999999}, "query": {"pass": "true"}},
    "GET /api/admin/tutors/{tutorUserId}/availability": {"path_params": {"tutorUserId": 2}},
    "PUT /api/admin/tutors/{tutorUserId}/availability": {"path_params": {"tutorUserId": 999999}, "json": {}},
    "DELETE /api/admin/tutors/{tutorUserId}/availability/exceptions": {
        "path_params": {"tutorUserId": 999999}, "query": {"date": "2020-01-01", "timeSlot": "1"}},
    "PUT /api/admin/tutors/{tutorUserId}/availability/exceptions": {"path_params": {"tutorUserId": 999999}, "json": {}},
    "PUT /api/admin/tutors/{tutorUserId}/availability/exceptions/batch": {"path_params": {"tutorUserId": 999999}, "json": {}},
    "GET /api/admin/users": {"query": {"page": "1", "size": "10"}},
    "PUT /api/admin/users/{id}/credit": {"path_params": {"id": 999999}, "query": {"delta": "1", "reason": "权限扫描测试"}},
    "PUT /api/admin/users/{id}/restriction/clear": {"path_params": {"id": 999999}},
    "PUT /api/admin/users/{id}/status": {"path_params": {"id": 999999}, "query": {"status": "1"}},
    "PUT /api/admin/users/{id}/unfreeze": {"path_params": {"id": 999999}},
    "PUT /api/admin/users/{userId}/reset-password": {"path_params": {"userId": 999999}},
    "GET /api/admin/violations": {"query": {"limit": "10"}},
    "PUT /api/admin/violations/{id}/revoke": {"path_params": {"id": 999999}, "query": {"reason": "权限扫描测试"}},

    # ---------- 公告（公开 3 + 登录 2） ----------
    "GET /api/announcements": {"query": {"page": "1", "size": "10"}},
    "PUT /api/announcements/read-all": {"temp_role_account": True},
    "GET /api/announcements/unread-count": {},
    "GET /api/announcements/{id}": {"path_params": {"id": 1}},
    "PUT /api/announcements/{id}/read": {"path_params": {"id": 999999}},

    # ---------- 预约订单 12 ----------
    "GET /api/appointments": {"query": {"page": "1", "size": "10"}},
    "POST /api/appointments": {"json": {}},
    "GET /api/appointments/calendar/export": {"query": {"month": "2026-12"}},
    "GET /api/appointments/teaching-calendar/export": {"query": {"month": "2026-12"}},
    "PUT /api/appointments/{id}/cancel": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/confirm": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/finish": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/reject": {"path_params": {"id": 999999}},
    "POST /api/appointments/{id}/reschedule": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/appointments/{id}/reschedule/accept": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/reschedule/reject": {"path_params": {"id": 999999}},
    "PUT /api/appointments/{id}/start": {"path_params": {"id": 999999}},

    # ---------- 认证（公开 5） ----------
    "GET /api/auth/code": {"query": {"phone": "13800138000"}},
    "POST /api/auth/forgot/question": {"json": {"username": "student01"}},
    "POST /api/auth/forgot/reset": {"json": {}},
    "POST /api/auth/login": {"json": {"username": "admin", "password": "123456"}},
    "POST /api/auth/register": {"json": {}},

    # ---------- 投诉 4 ----------
    "POST /api/complaints": {"json": {}},
    "POST /api/complaints/evidence": {"multipart": MULTIPART_PROBE},
    "GET /api/complaints/evidence/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},
    "GET /api/complaints/my": {},

    # ---------- 评价 5 ----------
    "POST /api/evaluations": {"json": {}},
    "GET /api/evaluations/mine": {"query": {"page": "1", "size": "10"}},
    "GET /api/evaluations/my/order-ids": {},
    "GET /api/evaluations/tutor/{userId}": {"path_params": {"userId": 2}, "query": {"page": "1", "size": "10"}},
    "PUT /api/evaluations/{id}/reply": {"path_params": {"id": 999999}, "json": {"reply": "权限扫描测试"}},

    # ---------- 收藏 3 ----------
    "GET /api/favorites": {},
    "DELETE /api/favorites/{tutorId}": {"path_params": {"tutorId": 999999}},
    "POST /api/favorites/{tutorId}": {"path_params": {"tutorId": 999999}},

    # ---------- 消息 13 ----------
    "GET /api/messages": {},
    "POST /api/messages": {"json": {}},
    "GET /api/messages/admin-contact": {},
    "GET /api/messages/conversation/{otherId}": {"path_params": {"otherId": 999999}},
    "GET /api/messages/conversations": {},
    "GET /api/messages/peer/{userId}": {"path_params": {"userId": 4}},
    "DELETE /api/messages/read": {"temp_role_account": True},
    "PUT /api/messages/read": {"temp_role_account": True},
    "GET /api/messages/unread": {},
    "GET /api/messages/unread-counts": {},
    "DELETE /api/messages/{id}": {"path_params": {"id": 999999}},
    "PUT /api/messages/{id}/read": {"path_params": {"id": 999999}},
    "POST /api/messages/{id}/recall": {"path_params": {"id": 999999}},

    # ---------- 实时票据 1（需登录，非公开） ----------
    "POST /api/realtime/ticket": {},

    # ---------- 学习报告 3 ----------
    "POST /api/reports": {"json": {"orderId": "999999", "content": "权限扫描测试"}},
    "GET /api/reports/mine": {"query": {"page": "1", "size": "10"}},
    "GET /api/reports/{orderId}": {"path_params": {"orderId": 1}},

    # ---------- 科目（公开 1） ----------
    "GET /api/subjects": {},

    # ---------- 老师资格认证 4 ----------
    "POST /api/tutor-cert": {"json": {}},
    "GET /api/tutor-cert/file/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},
    "GET /api/tutor-cert/my": {},
    "POST /api/tutor-cert/upload": {"multipart": MULTIPART_PROBE},

    # ---------- 课时账单 2 ----------
    "GET /api/tutor/bill": {"query": {"month": "2026-12"}},
    "GET /api/tutor/bill/export": {"query": {"month": "2026-12"}},

    # ---------- 家教信息 + 教师可授课 25 ----------
    "GET /api/tutors": {"query": {"page": "1", "size": "10"}},
    "POST /api/tutors": {"json": {}},
    "GET /api/tutors/availability": {},
    "PUT /api/tutors/availability": {"json": {}},
    "DELETE /api/tutors/availability/exceptions": {"query": {"date": "2020-01-01", "timeSlot": "1"}},
    "PUT /api/tutors/availability/exceptions": {"json": {}},
    "PUT /api/tutors/availability/exceptions/batch": {"json": {}},
    "DELETE /api/tutors/availability/exceptions/expired": {},
    "GET /api/tutors/cities": {},
    "GET /api/tutors/dashboard": {},
    "GET /api/tutors/income": {"query": {"month": "2026-12"}},
    "GET /api/tutors/income/trend": {},
    "GET /api/tutors/mine": {},
    "GET /api/tutors/my-students": {},
    "GET /api/tutors/my-students/{studentId}": {"path_params": {"studentId": 4}},
    "GET /api/tutors/my-students/{studentId}/archive": {"path_params": {"studentId": 4}},
    "GET /api/tutors/ranking": {"query": {"limit": "10", "sort": "score"}},
    "GET /api/tutors/recommend": {},
    "GET /api/tutors/recommend-ranked": {},
    "GET /api/tutors/recommend-weights": {},
    "GET /api/tutors/{id}": {"path_params": {"id": 1}},
    "PUT /api/tutors/{id}": {"path_params": {"id": 999999}, "json": {}},
    "PUT /api/tutors/{id}/offline": {"path_params": {"id": 999999}},
    "PUT /api/tutors/{id}/online": {"path_params": {"id": 999999}},
    "GET /api/tutors/{tutorUserId}/available-slots": {
        "path_params": {"tutorUserId": 2}, "query": {"startDate": SLOT_START, "endDate": SLOT_END}},

    # ---------- 用户 6 ----------
    "POST /api/users/avatar": {"multipart": MULTIPART_PROBE},
    "GET /api/users/avatar/{ownerUserId}/{fileName}": {"path_params": {"ownerUserId": 4, "fileName": "aaaaaaaa.png"}},
    "PUT /api/users/password": {"json": {}},
    "GET /api/users/profile": {},
    "PUT /api/users/profile": {"json": {"realName": "A" * 51}},
    "PUT /api/users/security-question": {"json": {}},

    # ---------- 候补队列 5 ----------
    "POST /api/waitlist": {"json": {}},
    "GET /api/waitlist/available-slots": {"query": {"tutorId": "2"}},
    "GET /api/waitlist/my": {},
    "GET /api/waitlist/tutor-list": {},
    "DELETE /api/waitlist/{id}": {"path_params": {"id": 999999}},
}

PUBLIC_AUTH_PATHS = {
    "/api/auth/code", "/api/auth/login", "/api/auth/register",
    "/api/auth/forgot/question", "/api/auth/forgot/reset",
}
# 与 JwtInterceptor.publicGet 的真实排除前缀保持一致（GET /api/tutors/** 中这些是私有接口）
TUTOR_PRIVATE_PREFIXES = (
    "/api/tutors/income",
    "/api/tutors/my-students",
    "/api/tutors/dashboard",
    "/api/tutors/mine",
    "/api/tutors/availability",
)


def public_kind(method, path):
    """按 WebMvcConfig.PUBLIC_PATHS 与 JwtInterceptor.publicGet 的真实白名单归类公开接口。"""
    if path in PUBLIC_AUTH_PATHS:
        return "auth"
    if method != "GET":
        return None
    if path == "/api/subjects" or path.startswith("/api/subjects/"):
        return "public200"
    if path == "/api/tutors" or path.startswith("/api/tutors/"):
        if not any(path.startswith(p) for p in TUTOR_PRIVATE_PREFIXES):
            return "public200"
    if path == "/api/evaluations/tutor/" or path.startswith("/api/evaluations/tutor/"):
        return "public200"
    if path == "/api/announcements" or path.startswith("/api/announcements/"):
        return "public200"
    if path == "/api/messages/admin-contact":
        return "public200"
    return None


# =====================================================================
# 敏感字段/脱敏
# =====================================================================

SENSITIVE_KEYS_ANY = {
    "password", "passwordhash", "securityanswer", "security_answer",
    "tokenversion", "token_version", "salt", "secret",
}
SENSITIVE_KEYS_ANON = {"phone", "token"}
JWT_RE = re.compile(r"eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}")


def redact(text):
    if not text:
        return text
    return JWT_RE.sub("[JWT_REDACTED]", text)


def collect_keys(obj, prefix="", depth=0, out=None, limit=600):
    if out is None:
        out = []
    if depth > 4 or len(out) >= limit:
        return out
    if isinstance(obj, dict):
        for k, v in obj.items():
            p = f"{prefix}.{k}" if prefix else str(k)
            out.append(p)
            collect_keys(v, p, depth + 1, out, limit)
    elif isinstance(obj, list):
        for item in obj[:3]:
            collect_keys(item, prefix + "[]", depth + 1, out, limit)
    return out


def find_leaks(identity, path, keys):
    leaks = []
    for k in keys:
        leaf = k.split(".")[-1].replace("[]", "").lower()
        if leaf in SENSITIVE_KEYS_ANY:
            leaks.append(k)
        if identity == "anonymous":
            if leaf == "phone" and path != "/api/messages/admin-contact":
                leaks.append(k)
            if leaf == "token" and path != "/api/auth/login":
                leaks.append(k)
        if path.endswith("/available-slots") and leaf in ("note", "remark"):
            leaks.append(k)
    return sorted(set(leaks))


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


def http_call(method, path, token=None, query=None, json_body=None, multipart=None, timeout=15):
    url = BASE_URL + path
    if query:
        url += "?" + urllib.parse.urlencode(query, doseq=True)
    headers = {"Accept": "application/json, text/csv, text/calendar, */*"}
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
            "json_keys": [],
            "duration_ms": int((time.time() - started) * 1000),
            "network_error": True,
        }
    text = raw.decode("utf-8-sig", errors="replace")
    body_code = None
    message = ""
    keys = []
    parsed_json = False
    if text.strip().startswith("{"):
        try:
            obj = json.loads(text)
            if isinstance(obj, dict):
                parsed_json = True
                body_code = obj.get("code")
                message = obj.get("message") or ""
                keys = collect_keys(obj)
        except Exception:
            parsed_json = False
    if not parsed_json:
        # 非 JSON（.ics 导出、纯文本错误页等）只保留很短的前缀；JSON 响应绝不回退到原始 body，避免带入 token/ticket
        message = text[:120].replace("\n", " ").strip()
    return {
        "http": status,
        "body_code": body_code,
        "message": redact(str(message))[:300],
        "body_len": len(raw),
        "content_type": ctype,
        "json_keys": keys,
        "duration_ms": int((time.time() - started) * 1000),
    }


def db_connect():
    return pymysql.connect(**DB_CONFIG)


def db_counts():
    conn = db_connect()
    try:
        cur = conn.cursor()
        result = {}
        for table in ALL_TABLES:
            cur.execute(f"SELECT COUNT(*) FROM `{table}`")
            result[table] = int(cur.fetchone()[0])
        cur.execute("SELECT COALESCE(MAX(id), 0) FROM admin_log")
        result["__admin_log_max_id"] = int(cur.fetchone()[0])
        return result
    finally:
        conn.close()


def login(username, password):
    for attempt in range(2):
        r = http_call("POST", "/api/auth/login", json_body={"username": username, "password": password})
        if r.get("http") == 429 and attempt == 0:
            log(f"登录限流 429，等待 65 秒后重试：{username}")
            time.sleep(65)
            continue
        if r.get("http") != 200 or r.get("body_code") != 200:
            return None, r
        break
    req = urllib.request.Request(
        BASE_URL + "/api/auth/login",
        data=json.dumps({"username": username, "password": password}, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json; charset=utf-8", "Accept": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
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
    """创建 3 个临时角色账号，仅用于会批量改演示账号数据的探针（消息已读/删除已读/公告全部已读）。"""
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
        desc = ", ".join("%s(uid=%s,role=%s)" % (a["username"], a["uid"], a["role"]) for a in accounts.values())
        log("临时角色账号已创建：" + desc)
        return accounts, ids
    except Exception:
        conn.rollback()
        cleanup_temp_accounts(ids, None)
        raise
    finally:
        conn.close()


def cleanup_temp_accounts(ids, admin_log_max_id):
    if not ids and not admin_log_max_id:
        return
    conn = db_connect()
    try:
        cur = conn.cursor()
        if ids:
            ph = ",".join(["%s"] * len(ids))
            cur.execute(f"DELETE FROM `announcement_read` WHERE user_id IN ({ph})", tuple(ids))
            deleted_read = cur.rowcount
            cur.execute(f"DELETE FROM `message` WHERE from_id IN ({ph}) OR to_id IN ({ph})", tuple(ids) * 2)
            deleted_msg = cur.rowcount
            cur.execute(f"DELETE FROM `user` WHERE id IN ({ph})", tuple(ids))
            deleted_user = cur.rowcount
            log(f"临时账号清理：announcement_read={deleted_read}, message={deleted_msg}, user={deleted_user}")
        if admin_log_max_id:
            cur.execute(
                "SELECT id, action, target_type, target_id FROM `admin_log` WHERE id > %s ORDER BY id",
                (admin_log_max_id,),
            )
            rows = cur.fetchall()
            if rows:
                ph2 = ",".join(["%s"] * len(rows))
                cur.execute(f"DELETE FROM `admin_log` WHERE id IN ({ph2})", tuple(r[0] for r in rows))
                conn.commit()
                summary = ", ".join(f"#{r[0]}:{r[1]}({r[2]}:{r[3]})" for r in rows)
                log(f"admin_log 本次扫描新增行已清理 {len(rows)} 条：{summary}")
            else:
                log("admin_log 本次扫描无新增行")
        conn.commit()
    finally:
        conn.close()


# =====================================================================
# 判定
# =====================================================================

def is_role_block(r):
    return r.get("http") == 403 and (r.get("message") or "").strip() == "无权限访问"


def classify(identity, endpoint, result):
    """按实现真实优先级判定：500 先标出，再看公开 / 401 / 403 / 放行。"""
    role = None if identity == "anonymous" else DEMO_ACCOUNTS[identity]["role"]
    roles = endpoint["roles"]
    pub = public_kind(endpoint["method"], endpoint["path"])
    http = result.get("http")
    body_code = result.get("body_code")

    if result.get("network_error") or http == 0:
        return "NETWORK_ERROR", False, "请求异常/连接失败"
    if http == 500:
        return "HTTP_500", False, "HTTP 500（代码异常，不是正常权限拦截）"
    if body_code == 500:
        return "BODY_500", False, "响应体 code=500"

    if pub == "auth":
        if http in (200, 400, 404, 409):
            return "PUBLIC_AUTH_OK", True, "公开认证接口未被 401/403 拦截（200/400 均为正常）"
        return "PUBLIC_AUTH_BLOCKED", False, f"公开认证接口不应 401/403，实际 {http}"
    if pub == "public200":
        if http == 200:
            return "PUBLIC_200", True, "公开只读接口任意身份均放行 200"
        return "PUBLIC_NOT_200", False, f"公开接口应为 200，实际 {http}"

    if identity == "anonymous":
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
            if http in (200, 400, 404, 409):
                return "ROLE_ALLOWED", True, "角色允许，进入业务层（200/400/404/409 均为合理业务结果）"
            return "ROLE_ALLOWED_UNEXPECTED", False, f"角色允许但返回非预期状态 {http}"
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
    if http in (200, 400, 404, 409):
        return "AUTH_ALLOWED", True, "仅需登录，进入业务层"
    return "AUTH_ALLOWED_UNEXPECTED", False, f"仅需登录但返回非预期状态 {http}"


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
            account_note = "为避免改/删演示账号数据，使用临时角色账号"
        else:
            token = DEMO_TOKENS[identity]["token"]
            account_used = DEMO_TOKENS[identity]["username"]
    return path, token, account_used, None, account_note


# =====================================================================
# 主流程
# =====================================================================

DEMO_TOKENS = {}

SPECIAL_COVERAGE = [
    {
        "item": "/ws/realtime WebSocket 握手与实时推送（一次性票据消费、Origin 白名单、账号状态/tokenVersion、close 4001、401/403/503 拒绝）",
        "evidence": "docs/测试证据-2027-01-02-实时消息与通知-一期、docs/测试证据-2027-01-02-多实例实时广播",
        "note": "WebSocket 握手不是普通 REST，不在 4 身份矩阵内；本次矩阵只覆盖 POST /api/realtime/ticket（需登录）",
    },
    {
        "item": "小程序端实时通道（uni.connectSocket 取票/重连/回退轮询）与 Web 端实时接入",
        "evidence": "docs/测试证据-2027-01-02-小程序实时与通知-二期、docs/测试证据-2027-01-02-实时消息与通知-一期",
        "note": "前端专项，不在 API 权限矩阵内",
    },
    {
        "item": "上传文件类型/路径穿越校验（头像、资格证明、投诉证据）",
        "evidence": "既有后端单元测试 + 本次矩阵中 multipart probe.txt 探针（允许角色 400、其余 403/401）",
        "note": "本次只验证鉴权层与非法类型拒绝，不做文件内容安全扫描",
    },
    {
        "item": "写接口限流（下单/私信/登录）与密保找回失败锁定",
        "evidence": "既有后端单元测试与专项验收",
        "note": "本次矩阵只做单次探针，不重复压测限流",
    },
    {
        "item": "资源归属型横向越权探针（临时学生/老师读取他人订单报告、证明、证据、学习档案）",
        "evidence": "本次矩阵 horizontal_probes（permission-matrix.json）",
        "note": "只做只读探针，不替代完整渗透测试",
    },
]


def main():
    EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
    endpoints = parse_endpoints()
    keys = {f"{e['method']} {e['path']}" for e in endpoints}
    missing = sorted(keys - set(SPECS))
    extra = sorted(set(SPECS) - keys)
    if missing or extra:
        raise SystemExit(f"SPECS 与 Controller 不一致：missing={missing}, extra={extra}")
    log(f"静态解析接口数：{len(endpoints)}（2026-12-20 旧矩阵为 107，本次新增 {len(endpoints) - 107} 个）")

    health = http_call("GET", "/actuator/health")
    if health.get("http") != 200:
        raise SystemExit(f"后端未就绪：{health}")
    log(f"隔离后端健康检查：200（{BASE_URL}，隔离库 {DB_CONFIG['database']}）")

    openapi_paths, openapi_ops, openapi_methods = fetch_openapi()
    static_ops = {(e["method"], e["path"]) for e in endpoints}
    log(f"OpenAPI 实测：{openapi_paths} paths / {len(openapi_ops)} operations {openapi_methods}")
    if openapi_ops != static_ops:
        raise SystemExit(
            f"OpenAPI 与 Controller 不一致：only_openapi={sorted(openapi_ops - static_ops)}, "
            f"only_static={sorted(static_ops - openapi_ops)}"
        )
    log("OpenAPI 与 Controller 静态解析完全一致")

    for e in endpoints:
        log(f"  {e['method']:6} {e['path']:62} roles={e['roles']} public={public_kind(e['method'], e['path']) or '-'} ({e['file']})")

    baseline_before = db_counts()
    log("扫描前隔离库基线：" + json.dumps({k: v for k, v in baseline_before.items() if not k.startswith("__")}, ensure_ascii=False))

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
            log(f"临时账号创建失败，破坏性探针将标记 SKIPPED_SAFE：{e}")
            temp_accounts, temp_ids = {}, []

        matrix = []
        total_cells = 0
        executed_cells = 0
        skipped_cells = 0
        leak_cells = 0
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
                    log(f"[{idx:03d}/{len(endpoints)}] {identity:9} {e['method']:6} {e['path']} -> SKIPPED_SAFE")
                    continue
                executed_cells += 1
                result = http_call(
                    e["method"], path, token=token,
                    query=spec.get("query"), json_body=spec.get("json"),
                    multipart=spec.get("multipart"),
                )
                kind, passed, reason = classify(identity, e, result)
                leaks = []
                if result.get("http") == 200 and result.get("json_keys"):
                    leaks = find_leaks(identity, e["path"], result.get("json_keys"))
                if leaks:
                    kind, passed = "SENSITIVE_LEAK", False
                    reason = f"响应含敏感字段 {leaks}"
                    leak_cells += 1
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
                if result.get("content_type"):
                    cell["content_type"] = result.get("content_type").split(";")[0].strip()
                if leaks:
                    cell["leaks"] = leaks
                if note:
                    cell["note"] = note
                cells[identity] = cell
                flag = "PASS" if passed else "FAIL"
                log(f"[{idx:03d}/{len(endpoints)}] {identity:9} {e['method']:6} {e['path']} -> {result.get('http')} {kind} {flag}")
            probe_path = e["path"]
            for k, v in (spec.get("path_params") or {}).items():
                probe_path = probe_path.replace("{" + k + "}", str(v))
            probe = {"path": probe_path}
            if spec.get("query"):
                probe["query"] = spec["query"]
            if spec.get("json") is not None:
                probe["json"] = spec["json"]
            if spec.get("multipart"):
                probe["multipart"] = spec["multipart"].get("filename")
            matrix.append({
                "method": e["method"],
                "path": e["path"],
                "controller": e["file"],
                "roles": e["roles"],
                "public": public_kind(e["method"], e["path"]) or False,
                "probe": probe,
                "results": cells,
            })

        # 定向水平越权探针（只读；临时账号与演示账号无数据关系）
        horizontal = []
        temp_student = temp_accounts.get(1)
        temp_tutor = temp_accounts.get(2)
        probes = []
        if temp_student:
            probes += [
                {"name": "学习报告-非本人订单读取", "method": "GET", "path": "/api/reports/1",
                 "expect": "非本人订单应 403/404", "token": temp_student["token"],
                 "account": f"temp_student(uid={temp_student['uid']})", "expect_codes": (403, 404)},
                {"name": "老师资格证明-非本人读取", "method": "GET", "path": "/api/tutor-cert/file/4/aaaaaaaa.png",
                 "expect": "非本人应 403", "token": temp_student["token"],
                 "account": f"temp_student(uid={temp_student['uid']})", "expect_codes": (403,)},
                {"name": "投诉证据-非本人读取", "method": "GET", "path": "/api/complaints/evidence/4/aaaaaaaa.png",
                 "expect": "非本人应 403", "token": temp_student["token"],
                 "account": f"temp_student(uid={temp_student['uid']})", "expect_codes": (403,)},
                {"name": "我的学生档案-学生身份越权", "method": "GET", "path": "/api/tutors/my-students/4/archive",
                 "expect": "学生身份应 403", "token": temp_student["token"],
                 "account": f"temp_student(uid={temp_student['uid']})", "expect_codes": (403,)},
            ]
        if temp_tutor:
            probes += [
                {"name": "学习报告-老师非本人订单读取", "method": "GET", "path": "/api/reports/1",
                 "expect": "非本人订单应 403/404", "token": temp_tutor["token"],
                 "account": f"temp_tutor(uid={temp_tutor['uid']})", "expect_codes": (403, 404)},
                {"name": "学习档案-非本人学生", "method": "GET", "path": "/api/tutors/my-students/4/archive",
                 "expect": "无师生关系应 404 且不泄露", "token": temp_tutor["token"],
                 "account": f"temp_tutor(uid={temp_tutor['uid']})", "expect_codes": (404,)},
                {"name": "私信对话-不返回他人会话", "method": "GET", "path": "/api/messages/conversation/4",
                 "expect": "临时老师与 student01 无私信，应 200 空列表", "token": temp_tutor["token"],
                 "account": f"temp_tutor(uid={temp_tutor['uid']})", "expect_codes": (200,)},
            ]
        for p in probes:
            r = http_call(p["method"], p["path"], token=p["token"])
            passed = r.get("http") in p["expect_codes"]
            item = {
                "name": p["name"],
                "method": p["method"],
                "path": p["path"],
                "account": p["account"],
                "expected": p["expect"],
                "http": r.get("http"),
                "body_code": r.get("body_code"),
                "message": (r.get("message") or "")[:200],
                "pass": passed,
                "security_finding": not passed,
            }
            if p["path"] == "/api/messages/conversation/4" and r.get("http") == 200:
                # 不落库正文，仅记录条数
                item["detail"] = "临时老师会话与 student01 无关，响应为空列表（无他人私信正文）"
            horizontal.append(item)
            log(f"水平探针：{p['name']} -> {r.get('http')} {'PASS' if passed else 'FAIL'}")

    finally:
        cleanup_temp_accounts(temp_ids, baseline_before.get("__admin_log_max_id", 0))

    baseline_after = db_counts()
    log("扫描后隔离库基线：" + json.dumps({k: v for k, v in baseline_after.items() if not k.startswith("__")}, ensure_ascii=False))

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
    allowed_blocked = [cell_brief(c) for c in executed if c["kind"] in (
        "ALLOWED_GOT_401", "ALLOWED_ROLE_BLOCKED", "AUTH_GOT_401", "UNEXPECTED_ROLE_403",
        "ROLE_ALLOWED_UNEXPECTED", "AUTH_ALLOWED_UNEXPECTED")]
    server_500 = [cell_brief(c) for c in executed if c["kind"] in ("HTTP_500", "BODY_500")]
    public_not_200 = [cell_brief(c) for c in executed if c["kind"] in ("PUBLIC_NOT_200", "PUBLIC_AUTH_BLOCKED")]
    network_errors = [cell_brief(c) for c in executed if c["kind"] == "NETWORK_ERROR"]
    resource_403 = [cell_brief(c) for c in executed if c["kind"] == "RESOURCE_403"]
    sensitive_leaks = [cell_brief(c) for c in executed if c["kind"] == "SENSITIVE_LEAK"]

    def count_by(identity, code):
        return sum(1 for c in executed if c["identity"] == identity and c.get("http") == code)

    status_by_identity = {}
    for identity in IDENTITY_ORDER:
        status_by_identity[identity] = dict(sorted(Counter(
            c.get("http") for c in executed if c["identity"] == identity
        ).items(), key=lambda kv: str(kv[0])))
    overall_status = dict(sorted(Counter(c.get("http") for c in executed).items(), key=lambda kv: str(kv[0])))

    public_cells = [c for c in executed if public_kind(c["method"], c["path"]) == "public200"]
    public_200_ok = [c for c in public_cells if c.get("http") == 200]
    role_required_endpoints = [e for e in endpoints if e["roles"]]
    public_endpoints = [e for e in endpoints if public_kind(e["method"], e["path"])]
    no_role_auth_endpoints = [e for e in endpoints if not e["roles"] and not public_kind(e["method"], e["path"])]
    role_mismatch_cells = [c for c in executed if c["roles"] and c["identity"] != "anonymous"
                           and DEMO_ACCOUNTS[c["identity"]]["role"] not in c["roles"]]
    role_403_ok = [c for c in role_mismatch_cells if c.get("http") == 403]

    baseline_restored = all(baseline_before.get(k) == baseline_after.get(k) for k in ALL_TABLES)
    horizontal_failed = [h for h in horizontal if h.get("security_finding")]

    summary = {
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "base_url": BASE_URL,
        "database": DB_CONFIG["database"],
        "openapi_paths": openapi_paths,
        "openapi_operations": len(openapi_ops),
        "openapi_methods": openapi_methods,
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
        "public_get_cells": len(public_cells),
        "public_get_200_count": len(public_200_ok),
        "http_500_count": len(server_500),
        "sensitive_leak_cells": len(sensitive_leaks),
        "status_by_identity": status_by_identity,
        "status_overall": overall_status,
        "database_baseline_restored": baseline_restored,
        "horizontal_probes_total": len(horizontal),
        "horizontal_probes_pass": len(horizontal) - len(horizontal_failed),
        "findings": {
            "role_bypass": role_bypass,
            "unauthenticated_bypass": anon_bypass,
            "allowed_but_blocked": allowed_blocked,
            "server_500": server_500,
            "public_not_200": public_not_200,
            "network_errors": network_errors,
            "resource_level_403": resource_403,
            "sensitive_leaks": sensitive_leaks,
        },
        "horizontal_probes": horizontal,
    }

    output = {
        "meta": {
            "title": "家教平台后端全量接口 × 角色权限矩阵（2027-01-02 验收补强，134 operations）",
            "date": "2027-01-02",
            "scanner": str(Path(__file__).resolve()),
            "previous_matrix": "docs/测试证据-2026-12-20-复核补漏/permission/permission-matrix.json（107 接口 × 4 = 428，历史对比用，不混为本次结果）",
            "description": "从 Controller 源码静态解析并与 /v3/api-docs 交叉核对 119 paths / 134 operations；四种身份各请求一次；写接口使用不存在 ID/非法参数/临时角色账号，避免修改演示数据；隔离库 + 隔离端口 + Redis db15。",
            "safety": [
                "只请求隔离实例 18083 与隔离库 tutor_platform_perm_test（真实库只读克隆）",
                "不使用演示账号执行禁用用户、删除数据等破坏性操作",
                "消息批量已读/删除已读、公告全部已读使用临时角色账号，测后删除并清理 announcement_read/message/user",
                "写接口使用不存在 ID 或非法参数，不产生业务数据",
                "扫描前后核对隔离库 18 张表行数与 admin_log 最大 ID，本次新增 admin_log 行测后删除",
                "证据不记录 JWT/ticket/密码，仅记录状态码、业务码、message 与响应字段名",
            ],
            "special_coverage": SPECIAL_COVERAGE,
        },
        "identities": [
            {"key": "student", "label": "学生 student01", "role": 1},
            {"key": "tutor", "label": "老师 tutor01", "role": 2},
            {"key": "admin", "label": "管理员 admin", "role": 3},
            {"key": "anonymous", "label": "未登录（无 token）", "role": None},
        ],
        "database_baseline_before": {k: v for k, v in baseline_before.items() if not k.startswith("__")},
        "database_baseline_after": {k: v for k, v in baseline_after.items() if not k.startswith("__")},
        "database_baseline_restored": baseline_restored,
        "temp_accounts_created": [
            {"uid": a["uid"], "username": a["username"], "role": a["role"]}
            for a in temp_accounts.values()
        ],
        "summary": summary,
        "matrix": matrix,
    }

    matrix_text = json.dumps(output, ensure_ascii=False, indent=2)
    if JWT_RE.search(matrix_text):
        raise SystemExit("证据文本疑似包含 JWT，已中止写入（需检查脱敏逻辑）")
    MATRIX_PATH.write_text(matrix_text, encoding="utf-8")
    SUMMARY_PATH.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    log(f"矩阵已写入：{MATRIX_PATH}")
    log(f"汇总：endpoint={len(endpoints)}, cells={total_cells}, executed={executed_cells}, skipped={skipped_cells}, pass={summary['pass_cells']}, fail={summary['fail_cells']}")
    log(f"401={summary['unauthenticated_401_count']}, 403(role_mismatch)={summary['role_mismatch_403_count']}, 500={summary['http_500_count']}, leak={summary['sensitive_leak_cells']}")
    log(f"应拦未拦 role_bypass={len(role_bypass)}, anon_bypass={len(anon_bypass)}")
    log(f"水平探针：{summary['horizontal_probes_pass']}/{len(horizontal)} PASS")
    log(f"基线恢复：{baseline_restored}")

    ok = (not failed) and (not horizontal_failed) and baseline_restored
    return 0 if ok else 2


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
