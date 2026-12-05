# -*- coding: utf-8 -*-
"""
2026-12-05 两个新增页面的真实点击验证（Web 修改密码页）
- 登录 student01 → 右上角头像菜单 → 修改密码
- 表单校验（两次不一致 / 新旧相同）
- 原密码错误 → 后端 400 文案回显
- 正常改密 → 强制退出 → 新密码复登
- 改回 123456 → 旧密码复登（还原基线）
- tutor01 也能进入该页（角色 2 放行）
所有截图存 docs/web-e2e-shots/pwd-*.png，结果存 docs/pwd-page-result.json
"""
import json
import time
from pathlib import Path

from playwright.sync_api import sync_playwright

BASE = "http://localhost:5173"
SHOT = Path(r"E:\毕业设计\project\docs\web-e2e-shots")
SHOT.mkdir(parents=True, exist_ok=True)
RESULT = Path(r"E:\毕业设计\project\docs\pwd-page-result.json")

RESULTS = []
JS_ERRORS = []
HTTP_ERRORS = []
EXPECTED_HTTP = {400, 401}


def rec(case, ok, detail=""):
    RESULTS.append({"case": case, "ok": ok, "detail": detail})
    print(f"[{'PASS' if ok else 'FAIL'}] {case}" + (f" :: {detail}" if detail else ""), flush=True)


def login(page, username, password):
    page.goto(BASE + "/login", wait_until="networkidle")
    page.fill("input[placeholder='用户名']", username)
    page.fill("input[placeholder='密码']", password)
    page.click(".submit-btn")
    page.wait_for_timeout(1800)
    return "/login" not in page.url


def open_pwd_page(page):
    page.click(".user-info")
    page.wait_for_timeout(400)
    page.get_by_text("修改密码", exact=True).click()
    page.wait_for_timeout(1200)
    return "/me/password" in page.url


def fill_form(page, old, new, confirm):
    inputs = page.locator("input")
    # 页面上只有三个密码框
    boxes = page.locator(".pwd-card input")
    boxes.nth(0).fill(old)
    boxes.nth(1).fill(new)
    boxes.nth(2).fill(confirm)


def toast_text(page, timeout=2500):
    try:
        page.wait_for_selector(".el-message", timeout=timeout)
        return page.locator(".el-message").first.inner_text()
    except Exception:
        return ""


def main():
    with sync_playwright() as p:
        browser = p.chromium.launch(
            headless=True,
            executable_path=r"C:\Users\33846\AppData\Local\ms-playwright\chromium-1248\chrome-win64\chrome.exe",
        )
        ctx = browser.new_context(viewport={"width": 1440, "height": 900})
        page = ctx.new_page()
        page.on("console", lambda m: JS_ERRORS.append(m.text) if m.type == "error" else None)
        page.on("pageerror", lambda e: JS_ERRORS.append(str(e)))
        page.on("response", lambda r: HTTP_ERRORS.append(f"{r.status} {r.url}") if r.status >= 400 and r.status not in EXPECTED_HTTP else None)

        # 1. 学生登录并进入改密页
        ok = login(page, "student01", "123456")
        rec("学生登录", ok, page.url)
        rec("头像菜单进入改密页", open_pwd_page(page), page.url)
        page.screenshot(path=str(SHOT / "pwd-01-page.png"))

        # 2. 两次输入不一致
        fill_form(page, "123456", "654321", "654322")
        page.locator(".pwd-card input").nth(2).blur()
        page.wait_for_timeout(500)
        err = page.locator(".el-form-item__error").first.inner_text() if page.locator(".el-form-item__error").count() else ""
        rec("两次输入不一致拦截", "不一致" in err, err)
        page.screenshot(path=str(SHOT / "pwd-02-mismatch.png"))

        # 3. 新旧密码相同
        fill_form(page, "123456", "123456", "123456")
        page.locator(".pwd-card input").nth(1).blur()
        page.wait_for_timeout(500)
        errs = page.locator(".el-form-item__error").all_inner_texts()
        rec("新旧密码相同拦截", any("相同" in e for e in errs), " | ".join(errs))
        page.screenshot(path=str(SHOT / "pwd-03-same.png"))

        # 4. 原密码错误
        fill_form(page, "000000", "654321", "654321")
        page.click("button:has-text('确认修改')")
        t = toast_text(page)
        rec("原密码错误回显", "原密码" in t, t)
        page.screenshot(path=str(SHOT / "pwd-04-wrong-old.png"))

        # 5. 正常改密
        fill_form(page, "123456", "654321", "654321")
        page.click("button:has-text('确认修改')")
        page.wait_for_timeout(2000)
        t2 = toast_text(page)
        on_login = "/login" in page.url
        rec("改密成功并退出", on_login, f"{t2} | url={page.url}")
        page.screenshot(path=str(SHOT / "pwd-05-success.png"))

        # 6. 新密码复登
        rec("新密码复登", login(page, "student01", "654321"), page.url)

        # 7. 改回 123456
        rec("再次进入改密页", open_pwd_page(page), page.url)
        fill_form(page, "654321", "123456", "123456")
        page.click("button:has-text('确认修改')")
        page.wait_for_timeout(2000)
        rec("改回 123456 并退出", "/login" in page.url, page.url)

        # 8. 旧密码复登（基线还原）
        rec("旧密码复登(基线还原)", login(page, "student01", "123456"), page.url)
        page.screenshot(path=str(SHOT / "pwd-06-restored.png"))

        # 9. 老师角色也能进
        rec("老师登录", login(page, "tutor01", "123456"), page.url)
        rec("老师可进入改密页", open_pwd_page(page), page.url)
        page.screenshot(path=str(SHOT / "pwd-07-tutor.png"))

        ctx.close()
        browser.close()

    summary = {"passed": sum(1 for r in RESULTS if r["ok"]), "total": len(RESULTS)}
    RESULT.write_text(json.dumps({
        "summary": summary,
        "cases": RESULTS,
        "js_errors": JS_ERRORS,
        "http_errors": HTTP_ERRORS,
    }, ensure_ascii=False, indent=2), encoding="utf-8")
    print("SUMMARY", summary, "js_errors", len(JS_ERRORS), "http_errors", len(HTTP_ERRORS))


if __name__ == "__main__":
    main()
