# -*- coding: utf-8 -*-
"""2026-12-20 第 7 轮：全通知/公告详情 + 全冲突与边界补充回归"""
import json, time, datetime, re, traceback, threading
import requests
import pymysql

BASE = 'http://localhost:8080/api'
DB = dict(host='127.0.0.1', port=3306, user='root', password='root', database='tutor_platform', charset='utf8mb4', autocommit=True)
OUT = r'E:\毕业设计\project\.tmp_compile\round7_supplement_result.json'
TODAY = datetime.date.today()
def day(n): return (TODAY + datetime.timedelta(days=n)).isoformat()
D0, D4, D5, D6, D7, D8, D9, D10 = day(0), day(4), day(5), day(6), day(7), day(8), day(9), day(10)
SLOTS = ['09:00-11:00', '13:00-15:00', '16:00-18:00', '19:00-21:00']
records = []
def rec(name, ok, detail=''):
    records.append({'name': name, 'pass': bool(ok), 'detail': str(detail)[:1000]})
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else ' || ' + str(detail)[:450]))
def ck(name, cond, detail=''):
    rec(name, cond, detail); return bool(cond)
def req(method, path, token=None, params=None, js=None, files=None):
    h = {'Authorization': 'Bearer ' + token} if token else {}
    try:
        r = requests.request(method, BASE + path, params=params, json=js, files=files, headers=h, timeout=25)
        try: b = r.json()
        except Exception: b = {'_raw': r.text[:400]}
        return r.status_code, b
    except Exception as e:
        return 0, {'_err': str(e)}
def is_ok(st, b):
    return st == 200 and isinstance(b, dict) and b.get('code') == 200
def ok(name, method, path, token=None, params=None, js=None, files=None, pred=None):
    st, b = req(method, path, token, params, js, files)
    passed = is_ok(st, b)
    detail = 'http=%s body=%s' % (st, json.dumps(b, ensure_ascii=False)[:700] if isinstance(b, dict) else str(b)[:400])
    if passed and pred is not None:
        try: passed = bool(pred(b.get('data'), b))
        except Exception as e: passed = False; detail += ' pred_err=' + str(e)
    rec(name, passed, detail)
    return b.get('data') if isinstance(b, dict) else None
def should_fail(name, method, path, token=None, params=None, js=None, files=None, expect_http=None):
    st, b = req(method, path, token, params, js, files)
    passed = (st in expect_http) if expect_http else (not is_ok(st, b))
    rec(name, passed, 'http=%s body=%s' % (st, json.dumps(b, ensure_ascii=False)[:600] if isinstance(b, dict) else str(b)[:400]))
    return st, b
def db_all(sql, args=None):
    conn = pymysql.connect(**DB)
    try:
        with conn.cursor(pymysql.cursors.DictCursor) as cur:
            cur.execute(sql, args or ()); return cur.fetchall()
    finally: conn.close()
def db_one(sql, args=None):
    rows = db_all(sql, args); return rows[0] if rows else None
def db_exec(sql, args=None):
    conn = pymysql.connect(**DB)
    try:
        with conn.cursor() as cur: cur.execute(sql, args or ())
    finally: conn.close()
def recs(d):
    if isinstance(d, dict): return d.get('records') or d.get('list') or []
    return d or []
def login(u, p='123456'):
    st, b = req('POST', '/auth/login', js={'username': u, 'password': p})
    if is_ok(st, b) and b.get('data'):
        return b['data']['token'], b['data']
    return None, {'http': st, 'body': b}
def group(fn, label):
    try: fn()
    except Exception as e:
        rec('GROUP EXCEPTION ' + label, False, str(e) + ' | ' + traceback.format_exc()[-900:])

TOK = {}; UID = {}
def main():
    # ---------- A. 通知 / 私信 / 公告详情全量校验 ----------
    def ga():
        for u in ['student_t01', 'student_t02', 'student_t03', 'student_t04', 'student_t05'] + ['tutor_t%02d' % i for i in range(1, 11)] + ['admin_t01']:
            TOK[u], d = login(u); UID[u] = d.get('userId') if d else None
        for u in ['student_t01', 'student_t02', 'tutor_t01', 'admin_t01', 'student_t05']:
            ck('登录 ' + u, bool(TOK.get(u)), UID.get(u))
        # 三个角色通知列表字段完整性、未读数一致性、无 type4 混入
        for u in ['student_t01', 'tutor_t01', 'admin_t01']:
            lst = ok(u + ' 通知列表接口', 'GET', '/messages', TOK[u])
            arr = lst if isinstance(lst, list) else []
            fields_ok = all(isinstance(m, dict) and m.get('id') is not None and str(m.get('content') or '') != '' and m.get('type') in (1, 2, 3) and m.get('createTime') for m in arr)
            ck(u + ' 全部通知均有 id/内容/类型/时间且不混入私信', fields_ok, 'n=%s sample=%s' % (len(arr), arr[:1]))
            unread_n = sum(1 for m in arr if m.get('isRead') in (0, False, None))
            uc = ok(u + ' 未读统计接口', 'GET', '/messages/unread-counts', TOK[u])
            ck(u + ' 通知未读数与列表逐条统计一致', isinstance(uc, dict) and uc.get('noticeUnread') == unread_n, 'api=%s list=%s' % (uc, unread_n))
            # 每条通知点开内容：内容非空、类型标签映射、关联订单号解析一致
            bad_rel = []
            for m in arr:
                c = str(m.get('content') or '')
                mt = re.search(r'订单(?:号)?\s*[：:]?\s*([A-Za-z0-9]{6,})', c)
                if mt:
                    if str(m.get('relatedOrderNo') or '') != mt.group(1):
                        bad_rel.append((m.get('id'), mt.group(1), m.get('relatedOrderNo')))
            ck(u + ' 含订单号的通知关联订单号解析完整', len(bad_rel) == 0, 'bad=%s total=%s' % (bad_rel[:3], len(arr)))
        # 点开未读通知并自动标记已读（先由老师确认订单生成一条发给学生的未读通知）
        stc, bc = req('POST', '/appointments', TOK['student_t01'], js={'tutorId': 602, 'subjectId': 2, 'appointDate': D10, 'timeSlot': SLOTS[0]})
        if is_ok(stc, bc):
            req('PUT', '/appointments/%s/confirm' % bc['data'], TOK['tutor_t01'])
        lst = ok('student_t01 通知列表用于逐条点开', 'GET', '/messages', TOK['student_t01'])
        unread = next((m for m in (lst or []) if m.get('isRead') == 0), None)
        if unread:
            before = ok('点开前未读数', 'GET', '/messages/unread-counts', TOK['student_t01'])
            ok('点开通知同时标记单条已读', 'PUT', '/messages/%s/read' % unread['id'], TOK['student_t01'])
            after = ok('点开后未读数', 'GET', '/messages/unread-counts', TOK['student_t01'])
            ck('点开未读通知后通知未读数-1', isinstance(before, dict) and isinstance(after, dict) and after.get('noticeUnread') == (before.get('noticeUnread') or 0) - 1 and before.get('privateUnread') == after.get('privateUnread'), 'before=%s after=%s' % (before, after))
            lst2 = ok('点开后通知列表', 'GET', '/messages', TOK['student_t01'])
            row = next((m for m in (lst2 or []) if m.get('id') == unread['id']), None)
            ck('点开的通知在列表显示已读且内容仍完整', isinstance(row, dict) and row.get('isRead') == 1 and str(row.get('content') or '') == str(unread.get('content') or ''), str(row)[:300])
        else:
            rec('存在未读通知用于点开测试', False, 'student_t01 无未读通知')
        # 私信详情与通知分离
        content1 = '详情回归私信_' + str(int(time.time()))
        ok('学生给老师发私信', 'POST', '/messages', TOK['student_t01'], js={'toId': UID['tutor_t01'], 'content': content1})
        convs = ok('老师会话列表含学生', 'GET', '/messages/conversations', TOK['tutor_t01'])
        ck('老师会话列表能点开会话', isinstance(convs, list) and any(c.get('otherId') == UID['student_t01'] or c.get('targetId') == UID['student_t01'] for c in convs), str(convs)[:400])
        conv_msgs = ok('老师点开会话看完整私信内容', 'GET', '/messages/conversation/%s' % UID['student_t01'], TOK['tutor_t01'])
        ck('私信详情含刚发送完整内容', isinstance(conv_msgs, list) and any(m.get('content') == content1 for m in conv_msgs), str(conv_msgs)[-2:])
        reply = '老师回复详情_' + str(int(time.time()))
        ok('老师回复私信', 'POST', '/messages', TOK['tutor_t01'], js={'toId': UID['student_t01'], 'content': reply})
        smsgs = ok('学生点开会话看完整双方消息', 'GET', '/messages/conversation/%s' % UID['tutor_t01'], TOK['student_t01'])
        ck('学生私信详情含双方完整内容', isinstance(smsgs, list) and any(m.get('content') == content1 for m in smsgs) and any(m.get('content') == reply for m in smsgs), str(smsgs)[-3:])
        notif_list = ok('私信不混入通知列表', 'GET', '/messages', TOK['student_t01'])
        ck('通知列表无 type4 私信', isinstance(notif_list, list) and all(m.get('type') in (1, 2, 3) for m in notif_list), 'n=%s' % len(notif_list or []))
        should_fail('不能给自己发私信', 'POST', '/messages', TOK['student_t01'], js={'toId': UID['student_t01'], 'content': '自己'})
        # 公开公告：逐条列表+详情完整，所有角色可看
        for u in ['student_t05', 'tutor_t01', 'admin_t01']:
            page = ok(u + ' 公告历史列表', 'GET', '/announcements', TOK[u], params={'page': 1, 'size': 100})
            arr = recs(page)
            ck(u + ' 公告列表字段完整', len(arr) >= 1 and all(a.get('id') and a.get('title') and a.get('content') and a.get('createTime') for a in arr), 'n=%s' % len(arr))
            all_detail_ok = True; bad = []
            for a in arr:
                st, b = req('GET', '/announcements/%s' % a['id'], TOK[u])
                if not (is_ok(st, b) and isinstance(b.get('data'), dict) and b['data'].get('title') == a.get('title') and str(b['data'].get('content') or '') == str(a.get('content') or '') and b['data'].get('createTime') == a.get('createTime')):
                    all_detail_ok = False; bad.append((a.get('id'), st, b))
            ck(u + ' 每条公告都能点进详情且标题/全文/时间与列表一致', all_detail_ok, 'bad=%s total=%s' % (bad[:2], len(arr)))
        # 学生逐条点开公告自动已读 + 未读数联动
        p5 = ok('student_t05 公告列表', 'GET', '/announcements', TOK['student_t05'], params={'page': 1, 'size': 100})
        arr5 = recs(p5)
        unread_ann = [a for a in arr5 if not a.get('isRead')]
        u0 = ok('student_t05 公告未读数', 'GET', '/announcements/unread-count', TOK['student_t05'])
        ck('student_t05 公告未读数与列表未读条数一致', u0 == len(unread_ann), 'api=%s list=%s' % (u0, len(unread_ann)))
        if unread_ann:
            aid0 = unread_ann[0]['id']
            ok('student_t05 点开未读公告详情', 'GET', '/announcements/%s' % aid0, TOK['student_t05'])
            ok('student_t05 点开公告标记已读', 'PUT', '/announcements/%s/read' % aid0, TOK['student_t05'])
            u1 = ok('student_t05 点开后公告未读数', 'GET', '/announcements/unread-count', TOK['student_t05'])
            ck('点开未读公告后未读数-1', u1 == u0 - 1, 'before=%s after=%s' % (u0, u1))
            d0 = ok('student_t05 已读后公告详情仍完整', 'GET', '/announcements/%s' % aid0, TOK['student_t05'])
            ck('已读公告详情 isRead=true 且正文非空', isinstance(d0, dict) and d0.get('isRead') is True and str(d0.get('content') or '') != '', str(d0)[:250])
        ok('student_t05 全部公告标记已读', 'PUT', '/announcements/read-all', TOK['student_t05'])
        u2 = ok('student_t05 全部已读后未读数', 'GET', '/announcements/unread-count', TOK['student_t05'])
        ck('全部公告已读后未读数为0', u2 == 0, str(u2))
        # 草稿公告不可被学生点开；发布后可点开；编辑后详情同步；删除后不可点开
        title = '详情回归公告_' + str(int(time.time()))
        a_id = ok('管理员新建公告草稿', 'POST', '/admin/announcements', TOK['admin_t01'], js={'title': title, 'content': '草稿正文：这条暂未发布', 'pinned': 1})
        should_fail('未发布公告学生点不开详情', 'GET', '/announcements/%s' % a_id, TOK['student_t05'])
        st, b = req('GET', '/announcements', TOK['student_t05'], params={'page': 1, 'size': 100})
        ck('未发布公告不在学生公告列表', all(a.get('id') != a_id for a in recs(b.get('data'))), str([a.get('id') for a in recs(b.get('data'))]))
        ok('管理员发布公告', 'PUT', '/admin/announcements/%s/status' % a_id, TOK['admin_t01'], params={'status': 1})
        dnew = ok('发布后学生点开公告详情', 'GET', '/announcements/%s' % a_id, TOK['student_t05'])
        ck('发布后公告详情完整', isinstance(dnew, dict) and dnew.get('title') == title and '草稿正文' in str(dnew.get('content')), str(dnew)[:300])
        ok('管理员编辑公告', 'PUT', '/admin/announcements/%s' % a_id, TOK['admin_t01'], js={'title': title + '_改', 'content': '更新后的完整公告正文\n第二行', 'pinned': 0})
        dedit = ok('编辑后学生重新点开公告详情', 'GET', '/announcements/%s' % a_id, TOK['student_t05'])
        ck('公告编辑后详情同步最新标题与多行正文', isinstance(dedit, dict) and dedit.get('title') == title + '_改' and '第二行' in str(dedit.get('content')), str(dedit)[:300])
        ok('清理测试公告', 'DELETE', '/admin/announcements/%s' % a_id, TOK['admin_t01'])
        should_fail('删除后公告详情不可访问', 'GET', '/announcements/%s' % a_id, TOK['student_t05'])
    group(ga, 'A 通知/私信/公告详情')

    # ---------- B. 下单冲突 / 并发 / 不可预约状态 / 状态机冲突 ----------
    def gb():
        s1, s2, s3 = TOK['student_t01'], TOK['student_t02'], TOK['student_t03']
        t1, t2, t3, t4 = TOK['tutor_t01'], TOK['tutor_t02'], TOK['tutor_t03'], TOK['tutor_t04']
        adm = TOK['admin_t01']
        def book(tok, tid, sid, d, slot):
            return req('POST', '/appointments', tok, js={'tutorId': tid, 'subjectId': sid, 'appointDate': d, 'timeSlot': slot})
        def cancel_if_ok(tok, st, b):
            if is_ok(st, b) and b.get('data'):
                req('PUT', '/appointments/%s/cancel' % b['data'], tok)
        # 今天边界允许
        st, b = book(s1, 602, 2, D0, '19:00-21:00')
        ck('预约今天(D0)允许', is_ok(st, b), 'http=%s body=%s' % (st, b))
        cancel_if_ok(s1, st, b)
        # 非法日期/时段/缺参
        should_fail('预约非法日期格式被拒', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': '2026/12/21', 'timeSlot': SLOTS[0]})
        should_fail('预约空日期被拒', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': '', 'timeSlot': SLOTS[0]})
        should_fail('预约非整点时段09:00-10:00被拒', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D4, 'timeSlot': '09:00-10:00'})
        should_fail('预约缺老师ID被拒', 'POST', '/appointments', s1, js={'subjectId': 2, 'appointDate': D4, 'timeSlot': SLOTS[0]})
        # 并发 A：两个学生抢同一老师同一时段 -> 仅 1 成功
        bar = threading.Barrier(2); res1 = [None, None]
        def w_book(idx, tok):
            bar.wait(); res1[idx] = book(tok, 602, 2, D4, SLOTS[0])
        ths = [threading.Thread(target=w_book, args=(0, s1)), threading.Thread(target=w_book, args=(1, s2))]
        [t.start() for t in ths]; [t.join() for t in ths]
        succ = [r for r in res1 if is_ok(*r)]
        ck('并发2学生抢同一老师同一时段仅1单成功', len(succ) == 1 and len([r for r in res1 if not is_ok(*r)]) == 1, str(res1))
        ck('并发抢同一老师时段后库中有效订单=1', db_one("SELECT COUNT(*) c FROM appointment WHERE tutor_id=160 AND appoint_date=%s AND time_slot=%s AND status IN (0,1,2,3)", (D4, SLOTS[0]))['c'] == 1, '')
        if succ:
            winner_tok = s1 if is_ok(*res1[0]) else s2
            cancel_if_ok(winner_tok, *succ[0])
        # 并发 B：同一学生抢两个不同老师同一时段 -> 仅 1 成功
        bar = threading.Barrier(2); res2 = [None, None]
        def w_stu(idx, tid):
            bar.wait(); res2[idx] = book(s1, tid, 2 if tid == 602 else 3, D4, SLOTS[1])
        ths = [threading.Thread(target=w_stu, args=(0, 602)), threading.Thread(target=w_stu, args=(1, 603))]
        [t.start() for t in ths]; [t.join() for t in ths]
        succ2 = [r for r in res2 if is_ok(*r)]
        ck('同一学生并发抢两个老师同一时段仅1单成功', len(succ2) == 1, str(res2))
        ck('并发双订后该学生该时段有效订单=1', db_one("SELECT COUNT(*) c FROM appointment WHERE student_id=%s AND appoint_date=%s AND time_slot=%s AND status IN (0,1,2,3)", (UID['student_t01'], D4, SLOTS[1]))['c'] == 1, '')
        if succ2: cancel_if_ok(s1, *succ2[0])
        # 并发 C：3 学生抢同一老师同一时段 -> 仅 1 成功
        bar = threading.Barrier(3); res3 = [None, None, None]
        def w3(idx, tok):
            bar.wait(); res3[idx] = book(tok, 602, 2, D4, SLOTS[2])
        ths = [threading.Thread(target=w3, args=(i, tok)) for i, tok in enumerate([s1, s2, s3])]
        [t.start() for t in ths]; [t.join() for t in ths]
        succ3 = [r for r in res3 if is_ok(*r)]
        ck('并发3学生抢同一老师同一时段仅1单成功', len(succ3) == 1, str(res3))
        if succ3: cancel_if_ok(s1 if is_ok(*res3[0]) else (s2 if is_ok(*res3[1]) else s3), *succ3[0])
        # 并发 D：同一学生同一请求重复并发 -> 1 成功
        bar = threading.Barrier(2); res4 = [None, None]
        def w4(idx):
            bar.wait(); res4[idx] = book(s1, 602, 2, D4, SLOTS[3])
        ths = [threading.Thread(target=w4, args=(0,)), threading.Thread(target=w4, args=(1,))]
        [t.start() for t in ths]; [t.join() for t in ths]
        succ4 = [r for r in res4 if is_ok(*r)]
        ck('同一学生同一时段重复并发下单仅1单成功', len(succ4) == 1, str(res4))
        if succ4: cancel_if_ok(s1, *succ4[0])
        # 老师的家教被自己预约拒绝
        should_fail('老师不能预约自己的家教信息', 'POST', '/appointments', t1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D5, 'timeSlot': SLOTS[0]})
        # 下架老师不可预约
        ok('老师下架自己的家教信息', 'PUT', '/tutors/604/offline', t3)
        should_fail('下架老师不可被预约', 'POST', '/appointments', s1, js={'tutorId': 604, 'subjectId': 4, 'appointDate': D5, 'timeSlot': SLOTS[0]})
        ok('老师重新上架', 'PUT', '/tutors/604/online', t3)
        # 账号禁用不可预约（即使 tutor.status=1）
        db_exec('UPDATE user SET status=0 WHERE id=%s', (UID['tutor_t04'],))
        should_fail('账号禁用老师不可被预约', 'POST', '/appointments', s1, js={'tutorId': 605, 'subjectId': 5, 'appointDate': D5, 'timeSlot': SLOTS[0]})
        db_exec('UPDATE user SET status=1 WHERE id=%s', (UID['tutor_t04'],))
        # 信用分低于60不可预约
        db_exec('UPDATE tutor SET credit_score=59 WHERE id=606')
        should_fail('信用分低于60的老师不可被预约', 'POST', '/appointments', s1, js={'tutorId': 606, 'subjectId': 1, 'appointDate': D5, 'timeSlot': SLOTS[0]})
        db_exec('UPDATE tutor SET credit_score=100 WHERE id=606')
        # 限制接单期内不可预约
        db_exec("UPDATE tutor SET restrict_until=DATE_ADD(NOW(), INTERVAL 1 DAY) WHERE id=607")
        should_fail('限制接单期内的老师不可被预约', 'POST', '/appointments', s1, js={'tutorId': 607, 'subjectId': 6, 'appointDate': D5, 'timeSlot': SLOTS[0]})
        db_exec('UPDATE tutor SET restrict_until=NULL WHERE id=607')
        # 正常可预约（清理）
        st, b = book(s1, 604, 4, D5, SLOTS[0])
        ck('状态恢复后老师可正常预约', is_ok(st, b), 'http=%s body=%s' % (st, b))
        # 状态机冲突：构造正常订单 I
        i_id = ok('构造状态机订单I', 'POST', '/appointments', s1, js={'tutorId': 608, 'subjectId': 2, 'appointDate': D5, 'timeSlot': SLOTS[2]})
        should_fail('待确认订单不能被学生直接完成', 'PUT', '/appointments/%s/finish' % i_id, s1)
        should_fail('待确认订单不能被老师直接开始授课', 'PUT', '/appointments/%s/start' % i_id, TOK['tutor_t07'])
        should_fail('无关老师不能确认别人的订单', 'PUT', '/appointments/%s/confirm' % i_id, TOK['tutor_t01'])
        ok('订单I老师确认', 'PUT', '/appointments/%s/confirm' % i_id, TOK['tutor_t07'])
        should_fail('已确认订单老师不能拒绝', 'PUT', '/appointments/%s/reject' % i_id, TOK['tutor_t07'])
        should_fail('已确认订单重复确认被拒', 'PUT', '/appointments/%s/confirm' % i_id, TOK['tutor_t07'])
        should_fail('已确认未开始订单学生不能直接完成', 'PUT', '/appointments/%s/finish' % i_id, s1)
        should_fail('已确认订单学生不能自助取消', 'PUT', '/appointments/%s/cancel' % i_id, s1)
        ok('订单I老师开始授课', 'PUT', '/appointments/%s/start' % i_id, TOK['tutor_t07'])
        should_fail('授课中订单学生不能取消', 'PUT', '/appointments/%s/cancel' % i_id, s1)
        should_fail('授课中订单老师不能再次开始', 'PUT', '/appointments/%s/start' % i_id, TOK['tutor_t07'])
        should_fail('无关学生不能完成别人订单', 'PUT', '/appointments/%s/finish' % i_id, s2)
        ok('订单I学生完成', 'PUT', '/appointments/%s/finish' % i_id, s1)
        should_fail('已完成订单不能再次完成', 'PUT', '/appointments/%s/finish' % i_id, s1)
        should_fail('已完成订单老师不能开始', 'PUT', '/appointments/%s/start' % i_id, TOK['tutor_t07'])
        # 待确认取消后不能再确认/取消
        j_id = ok('构造状态机订单J', 'POST', '/appointments', s1, js={'tutorId': 608, 'subjectId': 2, 'appointDate': D5, 'timeSlot': SLOTS[3]})
        ok('学生取消待确认订单J', 'PUT', '/appointments/%s/cancel' % j_id, s1)
        should_fail('已取消订单老师不能确认', 'PUT', '/appointments/%s/confirm' % j_id, TOK['tutor_t07'])
        should_fail('已取消订单不能重复取消', 'PUT', '/appointments/%s/cancel' % j_id, s1)
        # 收藏幂等
        ok('收藏陈老师第一次', 'POST', '/favorites/602', s1, js={})
        st, b = req('POST', '/favorites/602', s1, js={})
        fav = ok('收藏列表', 'GET', '/favorites', s1)
        ck('重复收藏不产生两条记录', isinstance(fav, list) and sum(1 for f in fav if (f.get('id') == 602 or f.get('tutorId') == 602)) == 1, 'repeat_http=%s list=%s' % (st, fav))
        ok('取消收藏清理', 'DELETE', '/favorites/602', s1)
        # DB 唯一性兜底静态核对
        ck('库中无同老师同时段有效重复订单', db_one("SELECT COUNT(*) c FROM (SELECT tutor_id,appoint_date,time_slot FROM appointment WHERE status IN (0,1,2) GROUP BY tutor_id,appoint_date,time_slot HAVING COUNT(*)>1) x")['c'] == 0, '')
        ck('库中无同学生同日期同时段重复有效/已完成课程', db_one("SELECT COUNT(*) c FROM (SELECT student_id,appoint_date,time_slot FROM appointment WHERE status IN (0,1,2,3) GROUP BY student_id,appoint_date,time_slot HAVING COUNT(*)>1) x")['c'] == 0, '')
    group(gb, 'B 下单冲突/并发/状态机')

    # ---------- C. 候补冲突 ----------
    def gc():
        s1, s2, s3, s4, s5 = [TOK['student_t0%d' % i] for i in range(1, 6)]
        # 陈老师刘老师 etc：把 tutor_t02(603,user161) D6 四档排满
        fill = []
        for i, tok in enumerate([s1, s2, s3, s4]):
            st, b = req('POST', '/appointments', tok, js={'tutorId': 603, 'subjectId': 3, 'appointDate': D6, 'timeSlot': SLOTS[i]})
            fill.append((st, b))
        ck('构造刘老师D6四档全满', all(is_ok(*x) for x in fill), str(fill))
        # s3 在赵老师 D6 09-11 也有课，用于测试候补学生自身冲突
        st, b = req('POST', '/appointments', s3, js={'tutorId': 604, 'subjectId': 4, 'appointDate': D6, 'timeSlot': SLOTS[0]})
        ck('构造s3同日期同时段另一门课', is_ok(st, b), 'http=%s body=%s' % (st, b))
        # 空闲时段不能候补
        should_fail('空闲时段仍不能加入候补', 'POST', '/waitlist', s5, js={'tutorId': 603, 'appointDate': D7, 'timeSlot': SLOTS[0]})
        # 学生同时段已有课不能候补其他老师满课时段
        should_fail('学生该时段已有课不能候补其他老师', 'POST', '/waitlist', s3, js={'tutorId': 603, 'appointDate': D6, 'timeSlot': SLOTS[0]})
        # 可候补列表过滤自己已有课/空闲；包含满课
        av = ok('s5可候补时段列表', 'GET', '/waitlist/available-slots', s5, params={'tutorId': 603})
        ck('可候补列表只含D6满课四档', isinstance(av, list) and len(av) == 4 and all(a.get('appointDate') == D6 for a in av), str(av)[:400])
        # 正常候补 + 重复候补拒绝
        w1 = ok('s5候补刘老师D6 09-11', 'POST', '/waitlist', s5, js={'tutorId': 603, 'appointDate': D6, 'timeSlot': SLOTS[0]})
        should_fail('同一学生同一时段重复候补被拒', 'POST', '/waitlist', s5, js={'tutorId': 603, 'appointDate': D6, 'timeSlot': SLOTS[0]}, expect_http=[400, 409])
        w2 = ok('s2候补刘老师D6 09-11排第二', 'POST', '/waitlist', s2, js={'tutorId': 603, 'appointDate': D6, 'timeSlot': SLOTS[0]})
        # 并发重复候补（同一学生同一时段两个请求）-> 只 1 条 active
        bar = threading.Barrier(2); wr = [None, None]
        def wjoin(idx):
            bar.wait(); wr[idx] = req('POST', '/waitlist', s5, js={'tutorId': 603, 'appointDate': D6, 'timeSlot': SLOTS[1]})
        ths = [threading.Thread(target=wjoin, args=(0,)), threading.Thread(target=wjoin, args=(1,))]
        [t.start() for t in ths]; [t.join() for t in ths]
        ck('同一学生并发重复候补仅1条成功', sum(1 for r in wr if is_ok(*r)) == 1, str(wr))
        ck('并发重复候补后库中仅1条有效候补', db_one("SELECT COUNT(*) c FROM slot_waitlist WHERE student_id=%s AND tutor_id=161 AND appoint_date=%s AND time_slot=%s AND status IN (0,1)", (UID['student_t05'], D6, SLOTS[1]))['c'] == 1, '')
        # 候补取消后可重新加入
        wc = ok('s5取消D6 13-15候补', 'DELETE', '/waitlist/%s' % [x for x in wr if is_ok(*x)][0][1].get('data'), s5) if any(is_ok(*x) for x in wr) else None
        wc_id = [x for x in wr if is_ok(*x)][0][1].get('data') if any(is_ok(*x) for x in wr) else None
        ck('s5候补D6 13-15', isinstance(wc_id, int), wc_id)
        my = ok('s5我的候补列表', 'GET', '/waitlist/my', s5)
        r1 = next((x for x in my if x.get('id') == w1), None) if isinstance(my, list) else None
        ck('s5候补排第1位', isinstance(r1, dict) and r1.get('queuePosition') == 1, str(r1))
        my2 = ok('s2我的候补列表', 'GET', '/waitlist/my', s2)
        r2 = next((x for x in my2 if x.get('id') == w2), None) if isinstance(my2, list) else None
        ck('s2候补排第2位', isinstance(r2, dict) and r2.get('queuePosition') == 2, str(r2))
        # 释放时段：队首通知，第二仍等待
        o1 = fill[0][1].get('data')
        ok('s1取消D6 09-11释放时段', 'PUT', '/appointments/%s/cancel' % o1, s1)
        time.sleep(0.8)
        my = ok('释放后s5我的候补', 'GET', '/waitlist/my', s5)
        r1b = next((x for x in my if x.get('id') == w1), None) if isinstance(my, list) else None
        my2 = ok('释放后s2我的候补', 'GET', '/waitlist/my', s2)
        r2b = next((x for x in my2 if x.get('id') == w2), None) if isinstance(my2, list) else None
        ck('释放后仅队首s5被通知(status=1)', isinstance(r1b, dict) and r1b.get('status') == 1, str(r1b))
        ck('释放后队尾s2仍等待(status=0)', isinstance(r2b, dict) and r2b.get('status') == 0, str(r2b))
        # 队首下单转正，第二不变
        st, b = req('POST', '/appointments', s5, js={'tutorId': 603, 'subjectId': 3, 'appointDate': D6, 'timeSlot': SLOTS[0]})
        ck('队首s5通知后下单成功', is_ok(st, b), 'http=%s body=%s' % (st, b))
        my = ok('s5转正后候补状态', 'GET', '/waitlist/my', s5)
        r1c = next((x for x in my if x.get('id') == w1), None) if isinstance(my, list) else None
        ck('s5候补已转化(status=2)', isinstance(r1c, dict) and r1c.get('status') == 2, str(r1c))
        my2 = ok('s5转正后s2候补状态', 'GET', '/waitlist/my', s2)
        r2c = next((x for x in my2 if x.get('id') == w2), None) if isinstance(my2, list) else None
        ck('s5转正后s2仍等待(status=0)', isinstance(r2c, dict) and r2c.get('status') == 0, str(r2c))
        # 老师候补队列和权限
        tl = ok('刘老师查看候补队列', 'GET', '/waitlist/tutor-list', TOK['tutor_t02'])
        ck('刘老师候补队列含s2', isinstance(tl, list) and any(str(x.get('studentName') or '').find('黄同学') >= 0 for x in tl), str(tl)[:350])
        # 不存在老师/未上架候补拒绝
        should_fail('未上架/不存在家教不能候补', 'POST', '/waitlist', s5, js={'tutorId': 999999, 'appointDate': D6, 'timeSlot': SLOTS[1]})
    group(gc, 'C 候补冲突与排队')

    # ---------- D. 调课冲突 / 同意冲突 / 拒绝原因长度 ----------
    def gd():
        s1, s2, s3, s5 = TOK['student_t01'], TOK['student_t02'], TOK['student_t03'], TOK['student_t05']
        def mk(sid, tid, subject, d, slot, confirm_tok=None):
            st, b = req('POST', '/appointments', sid, js={'tutorId': tid, 'subjectId': subject, 'appointDate': d, 'timeSlot': slot})
            if not is_ok(st, b): return None
            oid = b.get('data')
            if confirm_tok:
                s2c, b2 = req('PUT', '/appointments/%s/confirm' % oid, confirm_tok)
                if not is_ok(s2c, b2): return None
            return oid
        # 构造：s1 订单A（赵老师 D7 13-15）；s3 占用赵老师 D7 16-18；另 s1 自己 D8 09-11 有课
        A = mk(s1, 604, 4, D7, SLOTS[1], TOK['tutor_t03'])
        C = mk(s3, 604, 4, D7, SLOTS[2], TOK['tutor_t03'])
        Own = mk(s1, 605, 5, D8, SLOTS[0], TOK['tutor_t04'])
        ck('构造调课测试订单A/C/Own', bool(A and C and Own), [A, C, Own])
        # 1) 申请调到老师已被占用的时段：应在申请时就拒绝
        st, b = req('POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D7, 'newSlot': SLOTS[2]})
        ck('调课申请改为老师已占用时段被拒', not is_ok(st, b), 'http=%s body=%s' % (st, b))
        # 2) 申请调到学生自己已有其他课的时段：应在申请时就拒绝
        st, b = req('POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D8, 'newSlot': SLOTS[0]})
        ck('调课申请改为学生已有课冲突时段被拒', not is_ok(st, b), 'http=%s body=%s' % (st, b))
        # 3) 申请改为原时间：无意义的调课应拒绝
        st, b = req('POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D7, 'newSlot': SLOTS[1]})
        ck('调课申请改为原日期原时段被拒', not is_ok(st, b), 'http=%s body=%s' % (st, b))
        # 4) 调课日期边界：昨天/第31天/旧时段/午休时段拒绝
        should_fail('调课日期昨天被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': day(-1), 'newSlot': SLOTS[0]})
        should_fail('调课日期第31天被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': day(31), 'newSlot': SLOTS[0]})
        should_fail('调课旧时段被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D10, 'newSlot': '08:00-10:00'})
        should_fail('调课午休时段被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D10, 'newSlot': '11:00-13:00'})
        # 5) 非法日期也拒绝
        should_fail('调课非法日期格式被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': 'abc', 'newSlot': SLOTS[0]})
        # 6) 合法调课申请 -> 重复申请被拒
        ok('合法调课申请A->D10 19-21', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D10, 'newSlot': SLOTS[3]})
        should_fail('已有待处理调课时重复申请被拒', 'POST', '/appointments/%s/reschedule' % A, s1, js={'newDate': D10, 'newSlot': SLOTS[2]}, expect_http=[400, 409])
        # 7) 并发重复调课申请（新订单 F）-> 仅 1 条 pending
        F = mk(s1, 606, 1, D9, SLOTS[0], TOK['tutor_t05'])
        ck('构造并发调课订单F', bool(F), F)
        bar = threading.Barrier(2); rr = [None, None]
        def wres(idx):
            bar.wait(); rr[idx] = req('POST', '/appointments/%s/reschedule' % F, s1, js={'newDate': D9, 'newSlot': SLOTS[1]})
        ths = [threading.Thread(target=wres, args=(0,)), threading.Thread(target=wres, args=(1,))]
        [t.start() for t in ths]; [t.join() for t in ths]
        ck('并发重复提交调课申请仅1个成功', sum(1 for r in rr if is_ok(*r)) == 1, str(rr))
        ck('并发调课后库中pending仅1条', db_one("SELECT COUNT(*) c FROM reschedule WHERE order_id=%s AND status=0", (F,))['c'] == 1, '')
        # 8) 调课同意时目标时段被其他同学抢占 -> 同意失败、原时间不变、pending 仍在
        G = mk(s2, 608, 2, D9, SLOTS[1], TOK['tutor_t07'])
        ck('构造调课同意冲突订单G', bool(G), G)
        ok('s2申请G改到D10 09-11', 'POST', '/appointments/%s/reschedule' % G, s2, js={'newDate': D10, 'newSlot': SLOTS[0]})
        st, b = req('POST', '/appointments', s3, js={'tutorId': 608, 'subjectId': 2, 'appointDate': D10, 'timeSlot': SLOTS[0]})
        ck('抢占G目标时段成功', is_ok(st, b), 'http=%s body=%s' % (st, b))
        should_fail('目标时段被占后老师同意调课被拒', 'PUT', '/appointments/%s/reschedule/accept' % G, TOK['tutor_t07'])
        grow = db_one('SELECT appoint_date,time_slot FROM appointment WHERE id=%s', (G,))
        ck('同意失败后G原时间不变', grow and str(grow['appoint_date']) == D9 and grow['time_slot'] == SLOTS[1], str(grow))
        ck('同意失败后G调课申请仍待处理', db_one("SELECT COUNT(*) c FROM reschedule WHERE order_id=%s AND status=0", (G,))['c'] == 1, '')
        # 9) 老师拒绝调课并填写 280 字原因 -> 成功且落库截断<=255
        long_reason = '拒绝原因' * 70
        G2 = mk(s2, 609, 3, D10, SLOTS[1], TOK['tutor_t08'])
        ck('构造调课拒绝测试订单G2', bool(G2), G2)
        ok('s2申请G2调课', 'POST', '/appointments/%s/reschedule' % G2, s2, js={'newDate': D10, 'newSlot': SLOTS[2]})
        ok('老师填写超长原因拒绝调课', 'PUT', '/appointments/%s/reschedule/reject' % G2, TOK['tutor_t08'], params={'reason': long_reason})
        rrow = db_one('SELECT status, reject_reason FROM reschedule WHERE order_id=%s ORDER BY id DESC LIMIT 1', (G2,))
        ck('调课拒绝成功且原因按列宽截断<=255', rrow and rrow['status'] == 2 and rrow['reject_reason'] and len(rrow['reject_reason']) <= 255, 'len=%s status=%s' % (len(rrow['reject_reason']) if rrow and rrow['reject_reason'] else 0, rrow['status'] if rrow else None))
        # 10) 调课中的订单不能被开始/取消等冲突操作
        should_fail('有pending调课的订单不能拒绝原订单', 'PUT', '/appointments/%s/reject' % G, TOK['tutor_t07'])
        should_fail('有pending调课的订单不能开始授课', 'PUT', '/appointments/%s/start' % G, TOK['tutor_t07'])
        should_fail('有pending调课的订单不能取消', 'PUT', '/appointments/%s/cancel' % G, s2)
        # 11) 无关老师不能同意/拒绝调课
        should_fail('无关老师不能同意别人调课', 'PUT', '/appointments/%s/reschedule/accept' % G, TOK['tutor_t01'])
        should_fail('无关老师不能拒绝别人调课', 'PUT', '/appointments/%s/reschedule/reject' % G, TOK['tutor_t01'])
        # 12) 调课到第30天边界允许（然后拒绝清理）
        G3 = mk(s5, 610, 4, D10, SLOTS[2], TOK['tutor_t09'])
        ck('构造调课30天边界订单G3', bool(G3), G3)
        if G3:
            st, b = req('POST', '/appointments/%s/reschedule' % G3, s5, js={'newDate': day(30), 'newSlot': SLOTS[3]})
            ck('调课到第30天边界允许申请', is_ok(st, b), 'http=%s body=%s' % (st, b))
    group(gd, 'D 调课冲突/同意冲突/并发')

    # ---------- E. 权限越权补充 ----------
    def ge():
        s1, t1, a1 = TOK['student_t01'], TOK['tutor_t01'], TOK['admin_t01']
        for name, method, path, tok in [
            ('学生不能看管理员用户列表', 'GET', '/admin/users', s1),
            ('学生不能看管理员操作日志', 'GET', '/admin/logs', s1),
            ('学生不能新增公告', 'POST', '/admin/announcements', s1),
            ('老师不能新增公告', 'POST', '/admin/announcements', t1),
            ('学生不能处理投诉', 'PUT', '/admin/complaints/1/handle', s1),
            ('老师不能调整信用分', 'PUT', '/admin/users/%s/credit' % UID['student_t02'], t1),
            ('未登录不能看我的候补', 'GET', '/waitlist/my', None),
            ('未登录不能看通知', 'GET', '/messages', None),
        ]:
            st, b = req(method, path, tok)
            ck(name + (' 返回401' if tok is None else ' 返回403/400'), (st == 401 if tok is None else st in (400, 403) or (st == 200 and b.get('code') not in (200,))), 'http=%s body=%s' % (st, str(b)[:200]))
        should_fail('学生调用老师候补队列接口被403拒绝', 'GET', '/waitlist/tutor-list', s1, params={'tutorUserId': UID['tutor_t09']}, expect_http=[403])
    group(ge, 'E 越权补充')

    total = len(records); passed = sum(1 for r in records if r['pass']); failed = [r for r in records if not r['pass']]
    out = {'time': datetime.datetime.now().isoformat(), 'total': total, 'passed': passed, 'failed': len(failed), 'failed_items': failed, 'records': records}
    with open(OUT, 'w', encoding='utf-8') as f: json.dump(out, f, ensure_ascii=False, indent=2)
    print('SUMMARY total=%s passed=%s failed=%s' % (total, passed, len(failed)))
    if failed:
        print('=== FAILED ITEMS ===')
        for r in failed: print(' - ' + r['name'] + ' || ' + r['detail'][:300])

if __name__ == '__main__':
    main()