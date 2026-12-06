# -*- coding: utf-8 -*-
"""Web 端修改密码页真实点击验收（Playwright + Edge）"""
import json
import sys
import time
import traceback
import urllib.request
from pathlib import Path

from playwright.sync_api import sync_playwright, expect

BASE = "http://127.0.0.1:5173"
SHOT = Path(r"E:\毕业设计\project\docs\web-e2e-shots")
SHOT.mkdir(parents=True, exist_ok=True)
RESULTS = []
LOG = Path(r"E:\毕业设计\_tmp\web_password_e2e.log")


def log(msg):
    line = f"{time.strftime('%H:%M:%S')} {msg}"
    print(line, flush=True)
    with LOG.open("a", encoding="utf-8") as f:
        f.write(line + "\n")


def rec(name, ok, detail=""):
    RESULTS.append({"case": name, "ok": ok, "detail": detail})
    log(f"[{'PASS' if ok else 'FAIL'}] {name} :: {detail}")


def api_login(username, password):
    req = urllib.request.Request(
        "http://localhost:8080/api/auth/login",
        data=json.dumps({"username": username, "password": password}).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            body = json.loads(r.read())
            return r.status, body
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8", "replace"))


def shot(page, name):
    p = SHOT / f"web-pwd-{name}.png"
    page.screenshot(path=str(p), full_page=True)
    log(f"    截图 {p.name}")
    return p


def wait_message(page, text, timeout=7000):
    loc = page.locator(".el-message").filter(has_text=text)
    loc.first.wait_for(state="visible", timeout=timeout)
    return loc.first.inner_text()


def wait_form_error(page, text, timeout=7000):
    """前端表单规则错误是字段下方的 .el-form-item__error，不是全局 toast"""
    loc = page.locator(".el-form-item__error").filter(has_text=text)
    loc.first.wait_for(state="visible", timeout=timeout)
    return loc.first.inner_text()


def login(page, username, password):
    page.goto(f"{BASE}/login", wait_until="domcontentloaded")
    page.get_by_placeholder("用户名").fill(username)
    page.get_by_placeholder("密码").fill(password)
    page.get_by_role("button", name="登 录").click()
    page.wait_for_url(lambda u: "/login" not in u, timeout=12000)
    page.wait_for_timeout(800)


def open_password_page_via_menu(page):
    page.locator(".user-info").hover()
    menu = page.locator(".el-dropdown-menu").filter(has_text="修改密码").first
    menu.wait_for(state="visible", timeout=5000)
    has_item = menu.get_by_text("修改密码", exact=True).count() >= 1
    menu.get_by_text("修改密码", exact=True).click()
    page.wait_for_url("**/me/password", timeout=8000)
    page.wait_for_timeout(600)
    return has_item


def fill_pwd(page, old, new, confirm):
    page.get_by_placeholder("请输入当前密码").fill(old)
    page.get_by_placeholder("6-20 位").fill(new)
    page.get_by_placeholder("再次输入新密码").fill(confirm)


def submit(page):
    page.get_by_role("button", name="确认修改").click()


def logout(page):
    page.locator(".user-info").hover()
    item = page.locator(".el-dropdown-menu").get_by_text("退出登录", exact=True)
    item.wait_for(state="visible", timeout=5000)
    item.click()
    page.wait_for_url("**/login", timeout=8000)
    page.wait_for_timeout(500)


def main():
    LOG.write_text("", encoding="utf-8")
    status, body = api_login("student01", "123456")
    rec("前置：student01/123456 可登录", status == 200, f"http={status}")
    if status != 200:
        raise SystemExit("student01 初始密码不是 123456，已停止以免破坏基线")

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, channel="msedge")
        ctx = browser.new_context(viewport={"width": 1440, "height": 900}, locale="zh-CN")
        page = ctx.new_page()
        page.set_default_timeout(9000)

        # 1. 登录 + 右上角头像下拉有修改密码
        try:
            login(page, "student01", "123456")
            rec("1a 学生登录成功", "/login" not in page.url, page.url)
            page.locator(".user-info").hover()
            menu = page.locator(".el-dropdown-menu").filter(has_text="修改密码").first
            menu.wait_for(state="visible", timeout=5000)
            shot(page, "01-avatar-menu")
            ok = menu.get_by_text("修改密码", exact=True).count() >= 1
            rec("1b 头像下拉出现「修改密码」菜单项", ok)
        except Exception as e:
            rec("1 头像菜单", False, repr(e)); raise

        # 2. 进入页面渲染正常
        try:
            menu.get_by_text("修改密码", exact=True).click()
            page.wait_for_url("**/me/password", timeout=8000)
            page.wait_for_timeout(700)
            txt = page.locator("body").inner_text()
            shot(page, "02-password-page")
            ok = all(k in txt for k in ["修改密码", "原密码", "新密码", "确认密码"])
            rec("2 修改密码页渲染正常", ok, page.url)
        except Exception as e:
            rec("2 修改密码页渲染", False, repr(e)); raise

        # 3. 两次新密码不一致
        try:
            fill_pwd(page, "123456", "654321", "654322")
            submit(page)
            msg = wait_form_error(page, "两次输入的密码不一致")
            shot(page, "03-confirm-mismatch")
            rec("3 两次新密码不一致被前端拦截", True, msg)
        except Exception as e:
            rec("3 两次新密码不一致", False, repr(e))

        # 4. 新密码与原密码相同
        try:
            page.reload(wait_until="domcontentloaded"); page.wait_for_timeout(700)
            fill_pwd(page, "123456", "123456", "123456")
            submit(page)
            msg = wait_form_error(page, "新密码不能与原密码相同")
            shot(page, "04-same-as-old")
            rec("4 新密码与原密码相同被前端拦截", True, msg)
        except Exception as e:
            rec("4 新旧密码相同", False, repr(e))

        # 5. 原密码错误 -> 后端 400 文案
        try:
            page.reload(wait_until="domcontentloaded"); page.wait_for_timeout(700)
            fill_pwd(page, "000000", "654321", "654321")
            submit(page)
            msg = wait_message(page, "原密码不正确", timeout=10000)
            shot(page, "05-old-password-wrong")
            rec("5 原密码错误提示「原密码不正确」", True, msg)
        except Exception as e:
            rec("5 原密码错误", False, repr(e))

        # 6. 新密码 5 位
        try:
            page.reload(wait_until="domcontentloaded"); page.wait_for_timeout(700)
            fill_pwd(page, "123456", "12345", "12345")
            submit(page)
            msg = wait_form_error(page, "新密码长度需为 6-20 位")
            shot(page, "06-too-short")
            rec("6 新密码 5 位被长度校验拦截", True, msg)
        except Exception as e:
            rec("6 新密码长度", False, repr(e))

        # 7. 正常改成 654321
        try:
            page.reload(wait_until="domcontentloaded"); page.wait_for_timeout(700)
            fill_pwd(page, "123456", "654321", "654321")
            submit(page)
            page.wait_for_url("**/login", timeout=12000)
            msg = wait_message(page, "密码已修改", timeout=8000)
            shot(page, "07-change-success")
            rec("7 正常改密成功并跳回登录页", True, f"{msg} / {page.url}")
        except Exception as e:
            rec("7 正常改密", False, repr(e)); raise

        # 8. 新密码 654321 登录
        try:
            page.get_by_placeholder("用户名").fill("student01")
            page.get_by_placeholder("密码").fill("654321")
            page.get_by_role("button", name="登 录").click()
            page.wait_for_url(lambda u: "/login" not in u, timeout=12000)
            page.wait_for_timeout(700)
            shot(page, "08-login-new-password")
            rec("8 用 654321 登录成功", "/login" not in page.url, page.url)
        except Exception as e:
            rec("8 新密码登录", False, repr(e)); raise

        # 9. 改回 123456
        try:
            open_password_page_via_menu(page)
            fill_pwd(page, "654321", "123456", "123456")
            submit(page)
            page.wait_for_url("**/login", timeout=12000)
            wait_message(page, "密码已修改", timeout=8000)
            page.get_by_placeholder("用户名").fill("student01")
            page.get_by_placeholder("密码").fill("123456")
            page.get_by_role("button", name="登 录").click()
            page.wait_for_url(lambda u: "/login" not in u, timeout=12000)
            page.wait_for_timeout(600)
            shot(page, "09-restored-123456")
            rec("9 密码已改回 123456 且登录成功", "/login" not in page.url, page.url)
        except Exception as e:
            rec("9 改回 123456", False, repr(e)); raise

        # 10. 三种角色都能进
        try:
            # 学生已进，记录一次
            open_password_page_via_menu(page)
            ok_student = page.get_by_text("修改密码", exact=True).count() >= 1
            shot(page, "10a-student-password")
            rec("10a 学生角色可进 /me/password", ok_student, page.url)
            logout(page)

            login(page, "tutor01", "123456")
            ok_item = open_password_page_via_menu(page)
            ok_tutor = ok_item and page.get_by_text("修改密码", exact=True).count() >= 1
            shot(page, "10b-tutor-password")
            rec("10b 老师角色下拉有入口且可进页面", ok_tutor, page.url)
            logout(page)

            login(page, "admin", "123456")
            ok_item = open_password_page_via_menu(page)
            ok_admin = ok_item and page.get_by_text("修改密码", exact=True).count() >= 1
            shot(page, "10c-admin-password")
            rec("10c 管理员角色下拉有入口且可进页面", ok_admin, page.url)
        except Exception as e:
            rec("10 三种角色", False, repr(e))

        # 收尾 API 校验
        status, body = api_login("student01", "123456")
        rec("收尾：student01/123456 仍可登录", status == 200, f"http={status}")
        status2, _ = api_login("student01", "654321")
        rec("收尾：654321 已失效", status2 != 200, f"http={status2}")

        ctx.close(); browser.close()

    all_ok = all(r["ok"] for r in RESULTS)
    out = Path(r"E:\毕业设计\_tmp\web-password-results.json")
    out.write_text(json.dumps(RESULTS, ensure_ascii=False, indent=2), encoding="utf-8")
    log(f"RESULT {sum(1 for r in RESULTS if r['ok'])}/{len(RESULTS)} PASS")
    return 0 if all_ok else 2


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception:
        log(traceback.format_exc())
        # 尽量保存已跑结果
        Path(r"E:\毕业设计\_tmp\web-password-results.json").write_text(
            json.dumps(RESULTS, ensure_ascii=False, indent=2), encoding="utf-8")
        sys.exit(1)
