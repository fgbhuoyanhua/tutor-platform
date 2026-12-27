#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""家教预约平台 · 答辩演示数据重置脚本（仅限本地演示库）

用法示例：
  python scripts/demo_reset.py status
  python scripts/demo_reset.py reset                    # 只显示计划，不写库
  python scripts/demo_reset.py reset --yes              # 备份当前库 -> 恢复基线 -> 日期重基准 -> 清 Redis
  python scripts/demo_reset.py reset --backup-only      # 只做安全备份
  python scripts/demo_reset.py restore-backup --file docs/demo-backups/before-reset-xxxx.sql --yes

安全约束：
  - 只允许本地主机（127.0.0.1 / localhost / ::1）
  - 只允许白名单演示库名：tutor_platform、tutor_platform_demo、tutor_platform_*_demo / tutor_platform_*_test
  - reset 默认仅打印计划，必须显式 --yes 才执行；执行前自动完整备份，备份失败立即中止
  - 真正 reset 前若检测到后端端口（默认 8080）正在监听会中止，请先停止后端
  - Redis 只对指定 DB 执行 FLUSHDB（默认 db0，绝不 FLUSHALL）；Redis 不可用只告警不阻断数据库恢复
  - 日志不打印数据库/Redis 密码

依赖：Python 3.8+ 与 pymysql（本机已装）；MySQL 官方 mysqldump/mysql 存在时优先使用，找不到则自动退回纯 pymysql 导出/导入。
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path

try:
    import pymysql
    from pymysql.cursors import DictCursor
except Exception as exc:  # pragma: no cover
    sys.stderr.write("[错误] 缺少 pymysql 依赖：%s\n请使用已安装 pymysql 的 Python 运行（如 Python38）\n" % exc)
    sys.exit(1)

if hasattr(sys.stdout, "reconfigure"):
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

SCRIPT_DIR = Path(__file__).resolve().parent
PROJECT_DIR = SCRIPT_DIR.parent
DEFAULT_SNAPSHOT_DIR = SCRIPT_DIR / "demo_snapshot"
DEFAULT_BACKUP_DIR = PROJECT_DIR / "docs" / "demo-backups"

ALLOWED_HOSTS = {"127.0.0.1", "localhost", "::1"}
ALLOWED_DB_RE = re.compile(r"^(tutor_platform|tutor_platform_demo|tutor_platform_[a-z0-9_]+_(demo|test))$")
DEFAULT_BACKEND_PORT = 8080


class DemoResetError(Exception):
    pass


def info(msg):
    print(msg, flush=True)


def warn(msg):
    print("[警告] " + msg, flush=True)


def section(title):
    print("\n== " + title + " ==", flush=True)


# ---------------------------------------------------------------------------
# 目标校验与配置
# ---------------------------------------------------------------------------
def validate_target(host, database):
    h = (host or "").strip().lower()
    if h not in ALLOWED_HOSTS:
        raise DemoResetError(
            "拒绝执行：只允许本地数据库主机（127.0.0.1 / localhost / ::1），当前 host=%r。"
            "本脚本是本地答辩演示数据重置工具，不支持远程/生产数据库。" % host
        )
    if not database or not ALLOWED_DB_RE.match(database):
        raise DemoResetError(
            "拒绝执行：数据库名 %r 不在演示库白名单内。\n"
            "仅允许：tutor_platform、tutor_platform_demo、tutor_platform_*_demo、tutor_platform_*_test。\n"
            "如确需重置其他库，请确认它不是业务/生产库并手动操作。" % database
        )


def resolve_settings(args):
    env = os.environ
    host = args.host if args.host is not None else env.get("MYSQL_HOST", "127.0.0.1")
    port = int(args.port if args.port is not None else env.get("MYSQL_PORT", "3306"))
    user = args.user if args.user is not None else env.get("MYSQL_USER", "root")
    password = env.get("MYSQL_PASSWORD", "root")
    database = args.database if args.database is not None else env.get("DEMO_RESET_DATABASE", "tutor_platform")
    redis_host = args.redis_host if args.redis_host is not None else env.get("REDIS_HOST", "localhost")
    redis_port = int(args.redis_port if args.redis_port is not None else env.get("REDIS_PORT", "6379"))
    redis_db = int(args.redis_db if args.redis_db is not None else env.get("DEMO_RESET_REDIS_DB", "0"))
    redis_password = env.get("REDIS_PASSWORD", "")
    backend_port = int(
        args.backend_port if args.backend_port is not None else env.get("DEMO_RESET_BACKEND_PORT", str(DEFAULT_BACKEND_PORT))
    )
    snapshot_dir = Path(args.snapshot_dir) if args.snapshot_dir else DEFAULT_SNAPSHOT_DIR
    backup_dir = Path(args.backup_dir) if args.backup_dir else DEFAULT_BACKUP_DIR
    return {
        "host": host,
        "port": port,
        "user": user,
        "password": password,
        "database": database,
        "redis_host": redis_host,
        "redis_port": redis_port,
        "redis_db": redis_db,
        "redis_password": redis_password,
        "backend_port": backend_port,
        "snapshot_dir": snapshot_dir,
        "backup_dir": backup_dir,
    }


def safe_err(text, password):
    if not text:
        return ""
    if password:
        text = text.replace(password, "***")
    return text.strip()


# ---------------------------------------------------------------------------
# 基线 manifest 校验
# ---------------------------------------------------------------------------
def load_manifest(snapshot_dir):
    manifest_path = Path(snapshot_dir) / "manifest.json"
    if not manifest_path.exists():
        raise DemoResetError("基线清单缺失：%s" % manifest_path)
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except Exception as exc:
        raise DemoResetError("基线清单无法解析：%s（%s）" % (manifest_path, exc))
    sql_name = manifest.get("sql_file") or "baseline.sql"
    sql_path = Path(snapshot_dir) / sql_name
    if not sql_path.exists():
        raise DemoResetError("基线 SQL 缺失：%s" % sql_path)
    raw = sql_path.read_bytes()
    if len(raw) == 0:
        raise DemoResetError("基线 SQL 为空文件：%s" % sql_path)
    sha = hashlib.sha256(raw).hexdigest()
    expected_sha = manifest.get("sql_sha256")
    if not expected_sha or sha != expected_sha:
        raise DemoResetError(
            "基线文件完整性校验失败（SHA-256 不一致）：\n  期望：%s\n  实际：%s\n请确认 scripts/demo_snapshot/baseline.sql 未被改动或损坏。"
            % (expected_sha, sha)
        )
    if manifest.get("sql_bytes") is not None and int(manifest["sql_bytes"]) != len(raw):
        raise DemoResetError("基线文件大小与 manifest 不一致：期望 %s，实际 %s" % (manifest.get("sql_bytes"), len(raw)))
    manifest["_sql_path"] = sql_path
    manifest["_sql_sha256_actual"] = sha
    return manifest


def parse_anchor(manifest):
    anchor_str = manifest.get("anchor_time")
    if not anchor_str:
        raise DemoResetError("manifest 缺少 anchor_time")
    try:
        return datetime.datetime.strptime(anchor_str, "%Y-%m-%d %H:%M:%S")
    except Exception:
        raise DemoResetError("manifest.anchor_time 格式非法（应为 YYYY-MM-DD HH:MM:SS）：%r" % anchor_str)


# ---------------------------------------------------------------------------
# MySQL CLI 定位与调用
# ---------------------------------------------------------------------------
def locate_mysql_bin():
    """返回 (mysqldump_path, mysql_path) 或 (None, None)；可用 DEMO_RESET_FORCE_PYMYSQL=1 强制走 pymysql。"""
    if os.environ.get("DEMO_RESET_FORCE_PYMYSQL", "").lower() in ("1", "true", "yes"):
        return None, None
    candidates = []
    override = os.environ.get("DEMO_RESET_MYSQL_BIN_DIR")
    if override:
        candidates.append(Path(override))
    else:
        which_dump = shutil.which("mysqldump")
        which_mysql = shutil.which("mysql")
        if which_dump and which_mysql:
            return which_dump, which_mysql
        for base in (
            r"D:\Program Files\MySQL",
            r"C:\Program Files\MySQL",
            r"D:\phpstudy_pro\Extensions",
            r"C:\phpstudy_pro\Extensions",
        ):
            base_path = Path(base)
            if not base_path.exists():
                continue
            for child in sorted(base_path.glob("*")):
                candidates.append(child / "bin")
                candidates.append(child)
    for cand in candidates:
        dump = cand / ("mysqldump.exe" if os.name == "nt" else "mysqldump")
        mysql = cand / ("mysql.exe" if os.name == "nt" else "mysql")
        if dump.exists() and mysql.exists():
            return str(dump), str(mysql)
    return None, None


def cli_env(password):
    env = dict(os.environ)
    env["MYSQL_PWD"] = password or ""
    return env


def cli_dump(settings, out_path, tables_hint):
    dump_bin, _ = locate_mysql_bin()
    if not dump_bin:
        return False, "未找到 MySQL CLI（mysqldump/mysql）"
    cmd = [
        dump_bin,
        "-h", settings["host"],
        "-P", str(settings["port"]),
        "-u", settings["user"],
        "--single-transaction",
        "--routines",
        "--triggers",
        "--events",
        "--hex-blob",
        "--default-character-set=utf8mb4",
        "--set-gtid-purged=OFF",
        "--no-create-db",
        "--skip-comments",
        settings["database"],
    ]
    try:
        with open(out_path, "wb") as fh:
            proc = subprocess.run(cmd, stdout=fh, stderr=subprocess.PIPE, env=cli_env(settings["password"]))
        if proc.returncode != 0:
            return False, "mysqldump 退出码 %s：%s" % (proc.returncode, safe_err(proc.stderr.decode("utf-8", "replace"), settings["password"]))
        return True, ""
    except Exception as exc:
        return False, str(exc)


def cli_restore(settings, sql_path):
    _, mysql_bin = locate_mysql_bin()
    if not mysql_bin:
        return False, "未找到 mysql 客户端"
    cmd = [
        mysql_bin,
        "-h", settings["host"],
        "-P", str(settings["port"]),
        "-u", settings["user"],
        "--default-character-set=utf8mb4",
        settings["database"],
    ]
    try:
        with open(sql_path, "rb") as fh:
            proc = subprocess.run(cmd, stdin=fh, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                  env=cli_env(settings["password"]))
        if proc.returncode != 0:
            return False, "mysql 导入退出码 %s：%s" % (proc.returncode, safe_err(proc.stderr.decode("utf-8", "replace"), settings["password"]))
        return True, ""
    except Exception as exc:
        return False, str(exc)


# ---------------------------------------------------------------------------
# 纯 pymysql 导出 / 导入（无 MySQL CLI 时兜底）
# ---------------------------------------------------------------------------
def sql_quote_str(value):
    s = value
    s = s.replace("\\", "\\\\").replace("\0", "\\0").replace("\n", "\\n").replace("\r", "\\r")
    s = s.replace("'", "\\'").replace('"', '\\"').replace("\x1a", "\\Z")
    return "'" + s + "'"


def sql_literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "1" if value else "0"
    if isinstance(value, (int, float)):
        return str(value)
    if isinstance(value, datetime.datetime):
        return "'" + value.strftime("%Y-%m-%d %H:%M:%S") + "'"
    if isinstance(value, datetime.date):
        return "'" + value.strftime("%Y-%m-%d") + "'"
    if isinstance(value, datetime.timedelta):
        total = int(value.total_seconds())
        sign = "-" if total < 0 else ""
        total = abs(total)
        return "'%s%02d:%02d:%02d'" % (sign, total // 3600, (total % 3600) // 60, total % 60)
    if isinstance(value, (bytes, bytearray)):
        return "X'" + bytes(value).hex() + "'"
    # Decimal / str / 其他一律按字符串
    return sql_quote_str(str(value))


def pymysql_dump(conn, database, out_path):
    lines = [
        "-- TutorPlatform pymysql backup",
        "-- database: %s" % database,
        "-- created_at: %s" % datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "SET FOREIGN_KEY_CHECKS=0;",
    ]
    with conn.cursor() as cur:
        cur.execute("SHOW FULL TABLES WHERE Table_type='BASE TABLE'")
        tables = sorted([list(r.values())[0] for r in cur.fetchall()])
        for table in tables:
            cur.execute("SHOW CREATE TABLE `%s`" % table)
            create_row = cur.fetchone()
            create_sql = list(create_row.values())[1]
            lines.append("DROP TABLE IF EXISTS `%s`;" % table)
            lines.append(create_sql + ";")
            cur.execute("SHOW COLUMNS FROM `%s`" % table)
            cols = []
            for col in cur.fetchall():
                extra = (col.get("Extra") or "").upper()
                if "GENERATED" in extra:
                    continue
                cols.append(col["Field"])
            if not cols:
                continue
            col_list = ",".join("`%s`" % c for c in cols)
            cur.execute("SELECT %s FROM `%s`" % (col_list, table))
            for row in cur.fetchall():
                vals = ",".join(sql_literal(row[c]) for c in cols)
                lines.append("INSERT INTO `%s` (%s) VALUES (%s);" % (table, col_list, vals))
    lines.append("SET FOREIGN_KEY_CHECKS=1;")
    content = "\n".join(lines) + "\n"
    with open(str(out_path), "w", encoding="utf-8", newline="\n") as fh:
        fh.write(content)
    return len(tables)


def split_sql(text):
    """按分号切分 SQL，正确处理单/双引号、反引号、转义、-- / # 行注释与 /* */ 块注释。"""
    statements = []
    buf = []
    i = 0
    n = len(text)
    in_single = in_double = in_backtick = False
    in_line_comment = in_block_comment = False
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
                buf.append(ch)
            i += 1
            continue
        if in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                i += 2
            else:
                i += 1
            continue
        if in_single:
            buf.append(ch)
            if ch == "\\" and i + 1 < n:
                buf.append(nxt)
                i += 2
                continue
            if ch == "'":
                if nxt == "'":
                    buf.append(nxt)
                    i += 2
                    continue
                in_single = False
            i += 1
            continue
        if in_double:
            buf.append(ch)
            if ch == "\\" and i + 1 < n:
                buf.append(nxt)
                i += 2
                continue
            if ch == '"':
                if nxt == '"':
                    buf.append(nxt)
                    i += 2
                    continue
                in_double = False
            i += 1
            continue
        if in_backtick:
            buf.append(ch)
            if ch == "`":
                if nxt == "`":
                    buf.append(nxt)
                    i += 2
                    continue
                in_backtick = False
            i += 1
            continue
        if ch == "-" and nxt == "-" and (i + 2 >= n or text[i + 2] in " \t\r\n"):
            in_line_comment = True
            i += 2
            continue
        if ch == "#":
            in_line_comment = True
            i += 1
            continue
        if ch == "/" and nxt == "*":
            in_block_comment = True
            i += 2
            continue
        if ch == "'":
            in_single = True
            buf.append(ch)
            i += 1
            continue
        if ch == '"':
            in_double = True
            buf.append(ch)
            i += 1
            continue
        if ch == "`":
            in_backtick = True
            buf.append(ch)
            i += 1
            continue
        if ch == ";":
            stmt = "".join(buf).strip()
            if stmt:
                statements.append(stmt)
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1
    tail = "".join(buf).strip()
    if tail:
        statements.append(tail)
    return statements


def pymysql_restore(conn, sql_path):
    raw = Path(sql_path).read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"):
        raw = raw[3:]
    text = raw.decode("utf-8")
    statements = split_sql(text)
    with conn.cursor() as cur:
        cur.execute("SET FOREIGN_KEY_CHECKS=0")
        try:
            cur.execute("SHOW FULL TABLES WHERE Table_type='BASE TABLE'")
            existing = [list(r.values())[0] for r in cur.fetchall()]
            for t in existing:
                cur.execute("DROP TABLE IF EXISTS `%s`" % t)
            for stmt in statements:
                upper = stmt.lstrip().upper()
                if upper.startswith("SET FOREIGN_KEY_CHECKS"):
                    continue
                cur.execute(stmt)
        finally:
            cur.execute("SET FOREIGN_KEY_CHECKS=1")
    return len(statements)


# ---------------------------------------------------------------------------
# 数据库辅助
# ---------------------------------------------------------------------------
def connect_db(settings, autocommit=False):
    try:
        return pymysql.connect(
            host=settings["host"],
            port=settings["port"],
            user=settings["user"],
            password=settings["password"],
            database=settings["database"],
            charset="utf8mb4",
            autocommit=autocommit,
            cursorclass=DictCursor,
            connect_timeout=5,
        )
    except Exception as exc:
        raise DemoResetError("连接 MySQL 失败（%s:%s/%s）：%s" % (
            settings["host"], settings["port"], settings["database"], safe_err(str(exc), settings["password"])))


def list_tables(conn):
    with conn.cursor() as cur:
        cur.execute("SHOW FULL TABLES WHERE Table_type='BASE TABLE'")
        return sorted([list(r.values())[0] for r in cur.fetchall()])


def table_counts(conn):
    result = {}
    with conn.cursor() as cur:
        for t in list_tables(conn):
            cur.execute("SELECT COUNT(*) c FROM `%s`" % t)
            result[t] = int(cur.fetchone()["c"])
    return result


def order_status_counts(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT status, COUNT(*) c FROM appointment GROUP BY status ORDER BY status")
        return {str(r["status"]): int(r["c"]) for r in cur.fetchall()}


def scalar(conn, sql, args=None):
    with conn.cursor() as cur:
        cur.execute(sql, args or ())
        row = cur.fetchone()
        if not row:
            return None
        return list(row.values())[0]


def current_summary(conn):
    counts = table_counts(conn)
    status = order_status_counts(conn) if "appointment" in counts else {}
    subject_count = counts.get("subject", 0)
    core = []
    if "user" in counts:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT username, role, real_name, status FROM user WHERE username IN ('admin','tutor01','tutor02','student01') ORDER BY id"
            )
            core = cur.fetchall()
    return {"tables": counts, "order_status_counts": status, "subject_count": subject_count, "core_accounts": core}


# ---------------------------------------------------------------------------
# 备份
# ---------------------------------------------------------------------------
def create_backup(settings, backup_dir, prefix="before-reset"):
    backup_dir = Path(backup_dir)
    try:
        backup_dir.mkdir(parents=True, exist_ok=True)
    except Exception as exc:
        raise DemoResetError("创建备份目录失败：%s（%s）" % (backup_dir, exc))
    if not backup_dir.is_dir():
        raise DemoResetError("备份路径不是目录：%s" % backup_dir)
    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    target = backup_dir / ("%s-%s.sql" % (prefix, stamp))
    suffix = 1
    while target.exists():
        target = backup_dir / ("%s-%s-%d.sql" % (prefix, stamp, suffix))
        suffix += 1
    conn = connect_db(settings, autocommit=True)
    try:
        counts = table_counts(conn)
        has_rows = any(v > 0 for v in counts.values())
        used = "cli"
        ok, err = cli_dump(settings, target, counts)
        if not ok:
            if os.environ.get("DEMO_RESET_FORCE_PYMYSQL", "").lower() in ("1", "true", "yes"):
                warn("按 DEMO_RESET_FORCE_PYMYSQL 使用纯 pymysql 备份")
            elif err:
                warn("MySQL CLI 备份不可用或失败，改用纯 pymysql 导出：%s" % err)
            used = "pymysql"
            try:
                if target.exists():
                    target.unlink()
                pymysql_dump(conn, settings["database"], target)
            except Exception as exc:
                raise DemoResetError("纯 pymysql 备份失败：%s" % exc)
        # 校验备份文件
        if not target.exists() or target.stat().st_size <= 0:
            raise DemoResetError("备份文件为空或不存在：%s（已中止，未修改数据库）" % target)
        raw = target.read_bytes()
        if raw.startswith(b"\xef\xbb\xbf"):
            raw = raw[3:]
        text = raw.decode("utf-8", "replace")
        if counts:
            create_cnt = text.count("CREATE TABLE")
            if create_cnt < len(counts):
                raise DemoResetError(
                    "备份文件校验失败：CREATE TABLE 数量 %d 少于当前表数量 %d（已中止，未修改数据库）" % (create_cnt, len(counts))
                )
            if has_rows and "INSERT INTO" not in text:
                raise DemoResetError("备份文件校验失败：当前库有数据但备份未包含 INSERT 语句（已中止，未修改数据库）")
        return {"path": str(target), "bytes": target.stat().st_size, "method": used, "tables": len(counts), "has_rows": has_rows}
    finally:
        conn.close()


# ---------------------------------------------------------------------------
# 恢复 / 日期重基准 / 校验
# ---------------------------------------------------------------------------
def drop_all_tables(conn):
    with conn.cursor() as cur:
        cur.execute("SET FOREIGN_KEY_CHECKS=0")
        cur.execute("SHOW FULL TABLES WHERE Table_type='BASE TABLE'")
        existing = [list(r.values())[0] for r in cur.fetchall()]
        for t in existing:
            cur.execute("DROP TABLE IF EXISTS `%s`" % t)
        cur.execute("SET FOREIGN_KEY_CHECKS=1")
    return existing


def restore_sql_file(settings, sql_path, expected_tables=None):
    """恢复 SQL 到目标库：优先 mysql CLI，失败自动退回 pymysql；恢复前先清空目标库已有表。"""
    conn = connect_db(settings, autocommit=True)
    try:
        dropped = drop_all_tables(conn)
        if dropped:
            info("  已清空目标库现有表 %d 张：%s" % (len(dropped), ", ".join(dropped)))
        used = "cli"
        ok, err = cli_restore(settings, sql_path)
        if not ok:
            if os.environ.get("DEMO_RESET_FORCE_PYMYSQL", "").lower() in ("1", "true", "yes"):
                warn("按 DEMO_RESET_FORCE_PYMYSQL 使用纯 pymysql 导入")
            elif err:
                warn("mysql CLI 导入失败，改用纯 pymysql 导入：%s" % err)
            used = "pymysql"
            drop_all_tables(conn)
            try:
                pymysql_restore(conn, sql_path)
            except Exception as exc:
                raise DemoResetError("纯 pymysql 恢复失败：%s" % exc)
        tables = list_tables(conn)
        if expected_tables is not None and len(tables) != expected_tables:
            raise DemoResetError("恢复后表数量异常：期望 %d 张，实际 %d 张（%s）" % (
                expected_tables, len(tables), ", ".join(tables)))
        return {"method": used, "tables": tables}
    finally:
        conn.close()


def rebase_dates(conn, database, anchor_dt, now_dt=None):
    now = now_dt or datetime.datetime.now()
    date_days = (now.date() - anchor_dt.date()).days
    dt_seconds = int((now - anchor_dt).total_seconds())
    updated = []
    with conn.cursor() as cur:
        cur.execute(
            "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE FROM information_schema.COLUMNS "
            "WHERE TABLE_SCHEMA=%s AND DATA_TYPE IN ('date','datetime','timestamp') "
            "AND EXTRA NOT LIKE '%%STORED GENERATED%%' AND EXTRA NOT LIKE '%%VIRTUAL GENERATED%%' "
            "ORDER BY TABLE_NAME, ORDINAL_POSITION",
            (database,),
        )
        cols = cur.fetchall()
        for col in cols:
            t = col["TABLE_NAME"]
            c = col["COLUMN_NAME"]
            dtype = col["DATA_TYPE"].lower()
            if dtype == "date":
                if date_days == 0:
                    continue
                cur.execute(
                    "UPDATE `%s` SET `%s` = DATE_ADD(`%s`, INTERVAL %%s DAY) WHERE `%s` IS NOT NULL" % (t, c, c, c),
                    (date_days,),
                )
            else:
                if dt_seconds == 0:
                    continue
                cur.execute(
                    "UPDATE `%s` SET `%s` = DATE_ADD(`%s`, INTERVAL %%s SECOND) WHERE `%s` IS NOT NULL" % (t, c, c, c),
                    (dt_seconds,),
                )
            updated.append("%s.%s" % (t, c))
    conn.commit()
    return {"date_shift_days": date_days, "datetime_shift_seconds": dt_seconds, "columns": updated}


def verify_baseline(conn, manifest):
    problems = []
    counts = table_counts(conn)
    expected_tables = manifest.get("tables") or {}
    if len(counts) != int(manifest.get("table_count", len(expected_tables))):
        problems.append("表数量不一致：期望 %s，实际 %s" % (manifest.get("table_count"), len(counts)))
    for t, exp in expected_tables.items():
        actual = counts.get(t)
        if actual != exp:
            problems.append("表 %s 行数不一致：期望 %s，实际 %s" % (t, exp, actual))
    extra_tables = [t for t in counts if t not in expected_tables]
    if extra_tables:
        problems.append("存在基线之外的表：%s" % ", ".join(extra_tables))

    status = order_status_counts(conn)
    exp_status = manifest.get("order_status_counts") or {}
    if status != exp_status:
        problems.append("订单状态分布不一致：期望 %s，实际 %s" % (exp_status, status))

    subject_count = scalar(conn, "SELECT COUNT(*) FROM subject")
    if subject_count != int(manifest.get("subject_count", 6)):
        problems.append("科目数量不一致：期望 %s，实际 %s" % (manifest.get("subject_count"), subject_count))

    for acc in manifest.get("core_accounts") or []:
        row = None
        with conn.cursor() as cur:
            cur.execute("SELECT id, status FROM user WHERE username=%s", (acc["username"],))
            row = cur.fetchone()
        if not row:
            problems.append("缺少演示账号：%s" % acc["username"])
        elif int(row["status"]) != 1:
            problems.append("演示账号 %s 状态异常：status=%s（应为 1 正常）" % (acc["username"], row["status"]))

    # 日期重基准健康检查：待确认单必须是“刚下单不久”且未处于提醒状态
    with conn.cursor() as cur:
        cur.execute("SELECT MIN(create_time) mn, MAX(create_time) mx, MIN(remind_count) minr, MAX(remind_count) maxr FROM appointment WHERE status=0")
        row0 = cur.fetchone()
        if row0 and row0["mx"] is not None:
            now = datetime.datetime.now()
            age_min = (now - row0["mx"]).total_seconds() / 60.0
            if age_min > 60:
                problems.append("待确认订单最新下单时间距今 %.1f 分钟，超过 60 分钟（可能误触发 T1 提醒）" % age_min)
            if row0["maxr"] not in (0, None):
                problems.append("待确认订单 remind_count 应为 0，实际最大 %s" % row0["maxr"])
        cur.execute("SELECT COUNT(*) c FROM appointment WHERE status=1 AND appoint_date < CURDATE()")
        overdue = int(cur.fetchone()["c"])
        if overdue > 0:
            problems.append("存在 %d 条已预约(status=1)订单日期早于今天" % overdue)
        cur.execute("SELECT COUNT(*) c FROM appointment WHERE status=2 AND (start_time IS NULL OR start_time < DATE_SUB(NOW(), INTERVAL 3 DAY))")
        stale_teaching = int(cur.fetchone()["c"])
        if stale_teaching > 0:
            problems.append("存在 %d 条授课中(status=2)订单 start_time 为空或早于 3 天（会触发授课超时提醒）" % stale_teaching)
        cur.execute("SELECT COUNT(*) c FROM slot_waitlist WHERE status=1 AND expire_time IS NOT NULL AND expire_time <= NOW()")
        stale_wait = int(cur.fetchone()["c"])
        if stale_wait > 0:
            problems.append("存在 %d 条已通知候补记录已到过期时间（恢复后会被立即过期）" % stale_wait)
    return problems


# ---------------------------------------------------------------------------
# Redis 纯 socket 客户端（仅用 PING / SELECT / DBSIZE / FLUSHDB）
# ---------------------------------------------------------------------------
class RedisClient:
    def __init__(self, host, port, db, password="", timeout=3):
        self.sock = socket.create_connection((host, int(port)), timeout=timeout)
        self.buf = b""
        if password:
            self.command("AUTH", password)
        self.command("SELECT", str(db))
        self.db = db

    def _read_line(self):
        while b"\r\n" not in self.buf:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise IOError("Redis 连接已关闭")
            self.buf += chunk
        line, self.buf = self.buf.split(b"\r\n", 1)
        return line

    def _read_reply(self):
        line = self._read_line()
        prefix = line[:1]
        body = line[1:]
        if prefix == b"+":
            return body.decode("utf-8", "replace")
        if prefix == b"-":
            raise IOError("Redis 错误：" + body.decode("utf-8", "replace"))
        if prefix == b":":
            return int(body)
        if prefix == b"$":
            length = int(body)
            if length < 0:
                return None
            while len(self.buf) < length + 2:
                chunk = self.sock.recv(4096)
                if not chunk:
                    raise IOError("Redis 连接已关闭")
                self.buf += chunk
            data = self.buf[:length]
            self.buf = self.buf[length + 2:]
            return data.decode("utf-8", "replace")
        if prefix == b"*":
            count = int(body)
            return [self._read_reply() for _ in range(count)]
        raise IOError("未知 Redis 响应：%r" % line)

    def command(self, *args):
        parts = [b"*%d\r\n" % len(args)]
        for a in args:
            data = str(a).encode("utf-8")
            parts.append(b"$%d\r\n" % len(data))
            parts.append(data + b"\r\n")
        self.sock.sendall(b"".join(parts))
        return self._read_reply()

    def close(self):
        try:
            self.sock.close()
        except Exception:
            pass


def redis_probe(settings):
    try:
        client = RedisClient(settings["redis_host"], settings["redis_port"], settings["redis_db"], settings["redis_password"])
        try:
            pong = client.command("PING")
            size = client.command("DBSIZE")
            return {"ok": True, "pong": pong, "dbsize": int(size)}
        finally:
            client.close()
    except Exception as exc:
        return {"ok": False, "error": str(exc)}


def redis_clear_db(settings):
    client = RedisClient(settings["redis_host"], settings["redis_port"], settings["redis_db"], settings["redis_password"])
    try:
        client.command("PING")
        before = int(client.command("DBSIZE"))
        client.command("FLUSHDB")
        after = int(client.command("DBSIZE"))
        return {"db": settings["redis_db"], "before": before, "after": after}
    finally:
        client.close()


# ---------------------------------------------------------------------------
# 后端端口检查
# ---------------------------------------------------------------------------
def is_port_open(port, host="127.0.0.1", timeout=1.0):
    try:
        with socket.create_connection((host, int(port)), timeout=timeout):
            return True
    except Exception:
        return False


# ---------------------------------------------------------------------------
# 展示辅助
# ---------------------------------------------------------------------------
def print_summary_diff(current, manifest):
    exp_tables = manifest.get("tables") or {}
    section("当前库 vs 演示基线")
    all_tables = sorted(set(list(exp_tables.keys()) + list(current["tables"].keys())))
    diff_cnt = 0
    for t in all_tables:
        cur = current["tables"].get(t, 0)
        exp = exp_tables.get(t, 0)
        flag = "" if cur == exp else "  <-- 不一致"
        if flag:
            diff_cnt += 1
        info("  %-20s 当前=%-5d 期望=%-5d%s" % (t, cur, exp, flag))
    exp_status = manifest.get("order_status_counts") or {}
    status_text = " ".join("%s:%s" % (k, v) for k, v in sorted(current["order_status_counts"].items(), key=lambda kv: int(kv[0])))
    exp_status_text = " ".join("%s:%s" % (k, v) for k, v in sorted(exp_status.items(), key=lambda kv: int(kv[0])))
    info("  订单状态分布        当前=[%s] 期望=[%s]" % (status_text, exp_status_text))
    info("  科目数量            当前=%s 期望=%s" % (current["subject_count"], manifest.get("subject_count")))
    info("  核心账号            当前=%s" % ", ".join(
        "%s(%s,status=%s)" % (c["username"], c["real_name"], c["status"]) for c in current["core_accounts"]))
    same = (diff_cnt == 0 and current["order_status_counts"] == exp_status
            and current["subject_count"] == int(manifest.get("subject_count", 6)))
    return same


def print_plan(settings, manifest, backup_dir):
    section("执行计划（尚未执行任何写操作）")
    info("  目标数据库：%s:%s/%s（用户 %s，密码不显示）" % (settings["host"], settings["port"], settings["database"], settings["user"]))
    info("  基线快照  ：%s（anchor=%s，%d 张表，SHA-256 %s...）" % (
        manifest["_sql_path"], manifest.get("anchor_time"), manifest.get("table_count"), manifest["_sql_sha256_actual"][:16]))
    info("  1) 校验基线文件与目标库白名单/本地主机")
    info("  2) 检查后端端口 %s 是否在监听（在监听则中止）" % settings["backend_port"])
    info("  3) 自动完整备份当前库到：%s\\before-reset-<时间戳>.sql" % backup_dir)
    info("  4) 清空目标库现有表并导入基线（16 张表）")
    info("  5) 日期重基准：把基线中所有非生成列 DATE/DATETIME 字段按 now - anchor 平移，保证待确认/已预约/授课中订单相对当前时间仍然合理")
    info("  6) 校验表数量/行数/订单状态分布/核心账号/时间健康")
    info("  7) 清理 Redis db%s（仅 FLUSHDB 当前 DB，绝不 FLUSHALL；不可用只告警）" % settings["redis_db"])
    info("  8) 输出结果与下一步启动/登录冒烟提示")
    info("\n  以上操作会覆盖目标库 %s 的全部数据！确认执行请在命令末尾加 --yes。" % settings["database"])


# ---------------------------------------------------------------------------
# 子命令实现
# ---------------------------------------------------------------------------
def cmd_status(settings):
    validate_target(settings["host"], settings["database"])
    manifest = load_manifest(settings["snapshot_dir"])
    section("演示重置脚本 · 只读状态检查")
    info("  目标数据库：%s:%s/%s（用户 %s，密码不显示）" % (settings["host"], settings["port"], settings["database"], settings["user"]))
    info("  基线文件  ：%s（%d 字节，SHA-256 校验通过）" % (manifest["_sql_path"], manifest["_sql_path"].stat().st_size))
    info("  基线锚点  ：%s（%s）" % (manifest.get("anchor_time"), manifest.get("anchor_timezone", "Asia/Shanghai")))
    info("  基线摘要  ：%d 张表，订单状态分布 %s" % (
        manifest.get("table_count"), " ".join("%s:%s" % (k, v) for k, v in sorted(manifest["order_status_counts"].items(), key=lambda kv: int(kv[0])))))
    conn = connect_db(settings, autocommit=True)
    try:
        current = current_summary(conn)
    finally:
        conn.close()
    same = print_summary_diff(current, manifest)
    backend_up = is_port_open(settings["backend_port"])
    redis = redis_probe(settings)
    section("环境状态")
    info("  后端端口 %s：%s" % (settings["backend_port"], "正在监听（reset 前需先停止后端）" if backend_up else "未监听（可执行 reset）"))
    if redis["ok"]:
        info("  Redis %s:%s db%s：可用，当前 DBSIZE=%s" % (settings["redis_host"], settings["redis_port"], settings["redis_db"], redis["dbsize"]))
    else:
        info("  Redis %s:%s db%s：不可用（%s）；reset 时会告警但不阻断数据库恢复" % (
            settings["redis_host"], settings["redis_port"], settings["redis_db"], redis["error"]))
    section("结论")
    if same:
        info("  当前库与演示基线一致，无需重置。")
    else:
        info("  当前库与演示基线不一致（或为空库），建议执行：python scripts/demo_reset.py reset --yes")
    return 0


def cmd_reset(settings, args):
    validate_target(settings["host"], settings["database"])
    manifest = load_manifest(settings["snapshot_dir"])
    anchor_dt = parse_anchor(manifest)

    if args.backup_only:
        section("仅备份当前数据库")
        result = create_backup(settings, settings["backup_dir"])
        info("  备份完成：%s（%.1f KB，方式=%s，覆盖 %d 张表）" % (
            result["path"], result["bytes"] / 1024.0, result["method"], result["tables"]))
        return 0

    conn = connect_db(settings, autocommit=True)
    try:
        current = current_summary(conn)
    finally:
        conn.close()
    same = print_summary_diff(current, manifest)

    if not args.yes:
        print_plan(settings, manifest, settings["backup_dir"])
        info("  当前状态：%s" % ("与基线一致" if same else "与基线不一致（将被覆盖）"))
        info("  [dry-run] 未执行任何写操作。")
        return 0

    section("安全预检")
    backend_up = is_port_open(settings["backend_port"])
    if backend_up:
        raise DemoResetError(
            "检测到后端端口 %s 正在监听，已中止 reset。\n"
            "请先停止后端进程（例如关闭占用 %s 的 java 进程），再重新执行 reset --yes。\n"
            "避免恢复过程中定时任务/并发请求写入造成半状态。" % (settings["backend_port"], settings["backend_port"])
        )
    info("  后端端口 %s 未监听，通过。" % settings["backend_port"])
    info("  目标库 %s 属于本地演示库白名单，通过。" % settings["database"])

    section("1/5 自动备份当前库")
    backup = create_backup(settings, settings["backup_dir"])
    info("  已备份：%s（%.1f KB，方式=%s，%d 张表）" % (
        backup["path"], backup["bytes"] / 1024.0, backup["method"], backup["tables"]))

    section("2/5 恢复演示基线")
    t0 = time.time()
    restored = restore_sql_file(settings, manifest["_sql_path"], expected_tables=int(manifest["table_count"]))
    info("  恢复完成：方式=%s，共 %d 张表" % (restored["method"], len(restored["tables"])))

    section("3/5 日期重基准")
    conn = connect_db(settings, autocommit=True)
    try:
        rebase = rebase_dates(conn, settings["database"], anchor_dt)
        info("  锚点时间：%s → 当前时间：%s" % (anchor_dt.strftime("%Y-%m-%d %H:%M:%S"), datetime.datetime.now().strftime("%Y-%m-%d %H:%M:%S")))
        info("  DATE 列平移 %+d 天；DATETIME 列平移 %+d 秒；更新列 %d 个" % (
            rebase["date_shift_days"], rebase["datetime_shift_seconds"], len(rebase["columns"])))
    finally:
        conn.close()

    section("4/5 恢复后校验")
    conn = connect_db(settings, autocommit=True)
    try:
        problems = verify_baseline(conn, manifest)
        after = current_summary(conn)
    finally:
        conn.close()
    if problems:
        raise DemoResetError(
            "恢复后校验失败（备份保留在 %s，可用于回滚）：\n  - %s" % (backup["path"], "\n  - ".join(problems))
        )
    info("  校验通过：%d 张表行数、订单状态分布 %s、科目 %d、核心账号均与基线一致。" % (
        len(after["tables"]),
        " ".join("%s:%s" % (k, v) for k, v in sorted(after["order_status_counts"].items(), key=lambda kv: int(kv[0]))),
        after["subject_count"]))
    conn2 = connect_db(settings, autocommit=True)
    try:
        with conn2.cursor() as cur:
            cur.execute("SELECT MIN(create_time) mn, MAX(create_time) mx FROM appointment WHERE status=0")
            row = cur.fetchone()
            cur.execute("SELECT id, order_no, appoint_date, time_slot, start_time FROM appointment WHERE status=2 ORDER BY id")
            teaching = cur.fetchall()
        info("  待确认订单下单时间：%s ~ %s（相对当前时间新鲜，不会立即触发 T1-T4）" % (row["mn"], row["mx"]))
        for trow in teaching:
            info("  授课中订单：id=%s 单号=%s 预约=%s %s 开始授课=%s" % (
                trow["id"], trow["order_no"], trow["appoint_date"], trow["time_slot"], trow["start_time"]))
    finally:
        conn2.close()

    section("5/5 清理 Redis")
    try:
        cleared = redis_clear_db(settings)
        info("  Redis %s:%s db%s 已清理：清理前 DBSIZE=%d，清理后 DBSIZE=%d（仅 FLUSHDB 当前 DB）" % (
            settings["redis_host"], settings["redis_port"], cleared["db"], cleared["before"], cleared["after"]))
    except Exception as exc:
        warn("Redis 清理失败或不可用（不影响数据库已恢复）：%s" % exc)
        warn("如后端已启动，旧缓存/登录态/限流键可能残留；建议手动清理 Redis db%s 或重启后端。" % settings["redis_db"])

    elapsed = time.time() - t0
    section("完成")
    info("  目标库 %s 已重置为演示基线，耗时 %.1f 秒。" % (settings["database"], elapsed))
    info("  回滚备份：%s" % backup["path"])
    info("  回滚命令：python scripts/demo_reset.py restore-backup --file \"%s\" --yes" % backup["path"])
    info("  下一步：")
    info("    1) 启动后端（示例）：\"D:\\JavaWeb\\jdk-17.0.18\\bin\\java.exe\" -jar backend\\target\\tutor-platform-backend-1.0.0.jar --spring.profiles.active=dev")
    info("    2) 登录冒烟：student01 / tutor01 / tutor02 / admin，密码均为 123456；核心账号密保答案：%s" % manifest.get("demo_security_answer", "实验小学"))
    return 0


def cmd_restore_backup(settings, args):
    validate_target(settings["host"], settings["database"])
    if not args.file:
        raise DemoResetError("restore-backup 必须指定 --file <备份 SQL 路径>")
    sql_path = Path(args.file)
    if not sql_path.exists():
        raise DemoResetError("备份文件不存在：%s" % sql_path)
    if sql_path.stat().st_size <= 0:
        raise DemoResetError("备份文件为空：%s" % sql_path)
    manifest = load_manifest(settings["snapshot_dir"])
    section("恢复指定备份（回滚）")
    info("  目标数据库：%s:%s/%s" % (settings["host"], settings["port"], settings["database"]))
    info("  备份文件  ：%s（%.1f KB）" % (sql_path, sql_path.stat().st_size / 1024.0))
    if not args.yes:
        info("  [dry-run] 将先备份当前库，再清空目标库并用该文件恢复；未执行任何写操作。加 --yes 执行。")
        return 0
    if is_port_open(settings["backend_port"]):
        raise DemoResetError("检测到后端端口 %s 正在监听，请先停止后端再恢复备份。" % settings["backend_port"])
    safety = create_backup(settings, settings["backup_dir"], prefix="before-restore")
    info("  已先备份当前库：%s（%.1f KB）" % (safety["path"], safety["bytes"] / 1024.0))
    restored = restore_sql_file(settings, sql_path, expected_tables=None)
    conn = connect_db(settings, autocommit=True)
    try:
        counts = table_counts(conn)
    finally:
        conn.close()
    info("  恢复完成：方式=%s，共 %d 张表：%s" % (
        restored["method"], len(counts), ", ".join("%s=%s" % (k, v) for k, v in sorted(counts.items()))))
    info("  提示：备份恢复不会自动做日期重基准；如回滚到旧备份后日期过期，请再执行 reset --yes 回到演示基线。")
    return 0


def build_parser():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--host", help="MySQL 主机（仅允许 127.0.0.1/localhost/::1，默认取 MYSQL_HOST 或 127.0.0.1）")
    common.add_argument("--port", type=int, help="MySQL 端口（默认 MYSQL_PORT 或 3306）")
    common.add_argument("--user", help="MySQL 用户（默认 MYSQL_USER 或 root）")
    common.add_argument("--database", help="目标演示库名（默认 DEMO_RESET_DATABASE 或 tutor_platform；仅白名单内允许）")
    common.add_argument("--redis-host", help="Redis 主机（默认 REDIS_HOST 或 localhost）")
    common.add_argument("--redis-port", type=int, help="Redis 端口（默认 REDIS_PORT 或 6379）")
    common.add_argument("--redis-db", type=int, help="要清理的 Redis DB 编号（默认 DEMO_RESET_REDIS_DB 或 0；只执行 FLUSHDB）")
    common.add_argument("--backend-port", type=int, help="后端端口保护（默认 DEMO_RESET_BACKEND_PORT 或 8080；在监听时 reset 中止）")
    common.add_argument("--snapshot-dir", help="基线快照目录（默认 scripts/demo_snapshot）")
    common.add_argument("--backup-dir", help="自动备份目录（默认 docs/demo-backups）")

    parser = argparse.ArgumentParser(
        description="家教预约平台 · 本地演示数据重置脚本（默认只读/演练，reset 必须显式 --yes）",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        parents=[common],
        epilog=(
            "示例：\n"
            "  python scripts/demo_reset.py status\n"
            "  python scripts/demo_reset.py reset\n"
            "  python scripts/demo_reset.py reset --yes\n"
            "  python scripts/demo_reset.py reset --database tutor_platform_reset_test --redis-db 15 --backend-port 18081 --yes\n"
            "  python scripts/demo_reset.py reset --backup-only\n"
            "  python scripts/demo_reset.py restore-backup --file docs/demo-backups/before-reset-YYYYMMDD-HHMMSS.sql --yes\n"
        ),
    )

    sub = parser.add_subparsers(dest="command", required=True)
    p_status = sub.add_parser("status", parents=[common], help="只读检查：目标库、基线摘要、当前行数对比、后端/Redis 状态")
    p_status.set_defaults(func=cmd_status)

    p_reset = sub.add_parser("reset", parents=[common], help="恢复演示基线（默认只打印计划，需 --yes 才执行）")
    p_reset.add_argument("--yes", action="store_true", help="确认执行：备份当前库后覆盖目标库为演示基线并清 Redis")
    p_reset.add_argument("--backup-only", action="store_true", help="仅备份当前库，不恢复/不写库")
    p_reset.set_defaults(func=cmd_reset)

    p_restore = sub.add_parser("restore-backup", parents=[common], help="用指定备份 SQL 回滚当前演示库（先自动备份当前库）")
    p_restore.add_argument("--file", required=True, help="要恢复的备份 SQL 文件路径")
    p_restore.add_argument("--yes", action="store_true", help="确认执行回滚")
    p_restore.set_defaults(func=cmd_restore_backup)
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    settings = resolve_settings(args)
    try:
        return args.func(settings, args) if args.func in (cmd_reset, cmd_restore_backup) else args.func(settings)
    except DemoResetError as exc:
        sys.stderr.write("\n[错误] %s\n" % exc)
        return 1
    except KeyboardInterrupt:
        sys.stderr.write("\n[中止] 用户中断\n")
        return 130
    except Exception as exc:
        sys.stderr.write("\n[异常] %s: %s\n" % (type(exc).__name__, safe_err(str(exc), settings.get("password"))))
        return 1


if __name__ == "__main__":
    sys.exit(main())
