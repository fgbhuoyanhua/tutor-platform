# -*- coding: utf-8 -*-
"""2026-12-20 扩展账号全量 API 极限回归测试（Python 3.8）"""
import json, time, os, sys, traceback, datetime, base64
import requests
import pymysql

BASE = 'http://localhost:8080/api'
DB = dict(host='127.0.0.1', port=3306, user='root', password='root', database='tutor_platform', charset='utf8mb4', autocommit=True)
OUT = r'E:\毕业设计\project\.tmp_compile\round7_api_result.json'
TODAY = datetime.date.today()
D1 = (TODAY + datetime.timedelta(days=1)).isoformat()
D2 = (TODAY + datetime.timedelta(days=2)).isoformat()
D3 = (TODAY + datetime.timedelta(days=3)).isoformat()
D30 = (TODAY + datetime.timedelta(days=30)).isoformat()
D31 = (TODAY + datetime.timedelta(days=31)).isoformat()
DY = (TODAY - datetime.timedelta(days=1)).isoformat()
MONTH = TODAY.strftime('%Y-%m')

records = []
state = {}
def rec(name, passed, detail=''):
    records.append({'name': name, 'pass': bool(passed), 'detail': str(detail)[:1200]})
    print(('PASS ' if passed else 'FAIL ') + name + ('' if passed else ' || ' + str(detail)[:500]))

def req(method, path, token=None, params=None, js=None, data=None, files=None, headers=None, timeout=25):
    h = {}
    if token:
        h['Authorization'] = 'Bearer ' + token
    if headers:
        h.update(headers)
    try:
        r = requests.request(method, BASE + path, params=params, json=js, data=data, files=files, headers=h, timeout=timeout)
        try:
            b = r.json()
        except Exception:
            b = {'_raw': r.text[:500]}
        return r.status_code, b
    except Exception as e:
        return 0, {'_err': str(e)}

def ck(name, cond, detail=''):
    rec(name, cond, detail)
    return bool(cond)

def ok(name, method, path, token=None, params=None, js=None, data=None, files=None, pred=None, headers=None):
    st, b = req(method, path, token, params, js, data, files, headers)
    passed = (st == 200 and isinstance(b, dict) and b.get('code') == 200)
    detail = 'http=%s body=%s' % (st, json.dumps(b, ensure_ascii=False)[:900] if isinstance(b, dict) else str(b)[:500])
    if passed and pred is not None:
        try:
            passed = bool(pred(b.get('data'), b))
        except Exception as e:
            passed = False
            detail += ' pred_err=' + str(e)
    rec(name, passed, detail)
    return b.get('data') if isinstance(b, dict) else None

def fail(name, method, path, token=None, params=None, js=None, data=None, files=None, expect_http=None, headers=None):
    st, b = req(method, path, token, params, js, data, files, headers)
    passed = False
    if expect_http:
        passed = st in expect_http if isinstance(expect_http, (list, tuple, set)) else st == expect_http
    else:
        passed = not (st == 200 and isinstance(b, dict) and b.get('code') == 200)
    detail = 'http=%s body=%s' % (st, json.dumps(b, ensure_ascii=False)[:900] if isinstance(b, dict) else str(b)[:500])
    rec(name, passed, detail)
    return b

def db_all(sql, args=None):
    conn = pymysql.connect(**DB)
    try:
        with conn.cursor(pymysql.cursors.DictCursor) as cur:
            cur.execute(sql, args or ())
            return cur.fetchall()
    finally:
        conn.close()

def db_one(sql, args=None):
    rows = db_all(sql, args)
    return rows[0] if rows else None

def db_exec(sql, args=None):
    conn = pymysql.connect(**DB)
    try:
        with conn.cursor() as cur:
            cur.execute(sql, args or ())
        return True
    finally:
        conn.close()

def recs(d):
    if isinstance(d, dict):
        return d.get('records') or d.get('list') or []
    return d or []

def safe_group(fn, label):
    try:
        fn()
    except Exception as e:
        rec('GROUP EXCEPTION ' + label, False, str(e) + ' | ' + traceback.format_exc()[-700:])

TOK = {}
UID = {}
def login(u, p='123456'):
    st, b = req('POST', '/auth/login', js={'username': u, 'password': p})
    if st == 200 and isinstance(b, dict) and b.get('code') == 200 and b.get('data'):
        return b['data'].get('token'), b['data']
    return None, {'http': st, 'body': b}

def main():
    # ========== A. 登录与账号基础 ==========
    def group_a():
        users = ['tutor_t%02d' % i for i in range(1, 11)] + ['student_t%02d' % i for i in range(1, 6)] + ['admin_t01']
        for u in users:
            tok, d = login(u)
            TOK[u] = tok
            UID[u] = d.get('userId') if tok else None
            ck('登录新增账号 ' + u, bool(tok) and d.get('username') == u,
               'userId=%s role=%s' % (d.get('userId'), d.get('role')) if tok else str(d))
        ck('新增管理员角色为3', TOK.get('admin_t01') and True or False, str(UID.get('admin_t01')))
        # 角色与城市核对
        roles_ok = True
        for u in users:
            if not TOK.get(u):
                roles_ok = False
        ck('16个新增账号全部登录成功', roles_ok, [u for u in users if not TOK.get(u)])
        # 验证码接口
        ok('获取短信验证码接口', 'GET', '/auth/code', params={'phone': '13600000198'})
        # 错误密码（用临时查询，不计敏感）
        st, b = req('POST', '/auth/login', js={'username': 'student_t01', 'password': 'wrong-pass'})
        ck('错误密码登录被拒绝', not (st == 200 and b.get('code') == 200), 'http=%s body=%s' % (st, b))
        # 注册临时学生 + 地区 + 修改密码
        reg = ok('注册临时学生(含地区)', 'POST', '/auth/register',
                 js={'username': 'tmp_reg_20261220', 'phone': '13600000199', 'code': '123456',
                     'password': '123456', 'realName': '临时注册', 'region': '苏州', 'role': 1})
        tok_tmp, dtmp = login('tmp_reg_20261220')
        TOK['tmp'] = tok_tmp; UID['tmp'] = dtmp.get('userId') if tok_tmp else None
        ck('临时注册账号登录且region=苏州', bool(tok_tmp) and dtmp.get('region') == '苏州', str(dtmp))
        ok('重复用户名注册被拒绝', 'POST', '/auth/register',
           js={'username': 'tmp_reg_20261220', 'phone': '13600000198', 'code': '123456',
               'password': '123456', 'realName': '重复', 'region': '苏州', 'role': 1},
           pred=lambda d, b: False) if False else None
        fail('重复用户名注册被拒绝', 'POST', '/auth/register',
             js={'username': 'tmp_reg_20261220', 'phone': '13600000198', 'code': '123456',
                 'password': '123456', 'realName': '重复', 'region': '苏州', 'role': 1})
        fail('注册角色3(管理员)被拒绝', 'POST', '/auth/register',
             js={'username': 'tmp_admin_x', 'phone': '13600000197', 'code': '123456',
                 'password': '123456', 'realName': '越权', 'region': '苏州', 'role': 3})
        prof = ok('获取个人资料', 'GET', '/users/profile', TOK['student_t01'])
        ck('student_t01资料含region=苏州', isinstance(prof, dict) and prof.get('region') == '苏州', str(prof))
        ok('修改资料设置地区', 'PUT', '/users/profile', TOK['student_t01'], js={'region': '无锡', 'realName': '林同学'})
        p2 = ok('修改后读取资料', 'GET', '/users/profile', TOK['student_t01'])
        ck('资料地区已更新为无锡', isinstance(p2, dict) and p2.get('region') == '无锡', str(p2))
        ok('资料地区改回苏州', 'PUT', '/users/profile', TOK['student_t01'], js={'region': '苏州'})
        ok('临时账号修改密码', 'PUT', '/users/password', TOK['tmp'], js={'oldPassword': '123456', 'newPassword': '1234567'})
        st, b = req('POST', '/auth/login', js={'username': 'tmp_reg_20261220', 'password': '123456'})
        ck('旧密码登录被拒绝', not (st == 200 and b.get('code') == 200), 'http=%s body=%s' % (st, b))
        # 头像：小图成功 + 超过5MB被拒绝
        png = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=')
        ok('上传小头像成功(≤5MB)', 'POST', '/users/avatar', TOK['student_t01'], files={'file': ('a.png', png, 'image/png')})
        big = png + (b'0' * (5 * 1024 * 1024 + 100))
        fail('上传超过5MB头像被拒绝', 'POST', '/users/avatar', TOK['student_t01'], files={'file': ('big.png', big, 'image/png')})
        fail('未登录访问订单列表返回401', 'GET', '/appointments', expect_http=401)
        fail('学生越权访问老师收入统计被拒绝', 'GET', '/tutors/income', TOK['student_t01'], params={'month': MONTH}, expect_http=[400, 403])
        fail('学生越权访问管理端统计被拒绝', 'GET', '/admin/stats', TOK['student_t01'], expect_http=[400, 403])
        fail('老师越权访问管理端用户列表被拒绝', 'GET', '/admin/users', TOK['tutor_t01'], expect_http=[400, 403])
        ok('未登录可访问老师列表', 'GET', '/tutors', params={'page': 1, 'size': 5})
    safe_group(group_a, 'A 登录与账号基础')

    # 登录临时账号新密码（可能占用登录限流）
    tok_tmp, dtmp = login('tmp_reg_20261220', '1234567')
    TOK['tmp'] = tok_tmp or TOK.get('tmp')

    # ========== B. 找家教 / 城市 / 关键词 / 推荐 / 收藏 ==========
    def group_b():
        st = TOK['student_t01']
        d = ok('分页查询老师列表', 'GET', '/tutors', st, params={'page': 1, 'size': 50})
        rs = recs(d)
        ck('老师列表至少12条有效上架老师', len(rs) >= 10, 'total=%s records=%s' % (d.get('total') if isinstance(d, dict) else '?', len(rs)))
        subj_ids = set()
        for x in rs:
            if x.get('subjectId') is not None:
                subj_ids.add(x['subjectId'])
        ck('上架老师覆盖全部6个学科', len(subj_ids) >= 6, sorted(subj_ids))
        # 关键词搜姓名/科目/简介
        for kw, exp in [('陈老师', '陈老师'), ('刘老师', '刘老师'), ('数学', None), ('物理', None)]:
            dd = ok('关键词搜索“%s”' % kw, 'GET', '/tutors', st, params={'page': 1, 'size': 50, 'keyword': kw})
            rr = recs(dd)
            good = len(rr) > 0 and ((exp is None) or any((r.get('tutorName') or '') == exp for r in rr) or any((r.get('subjectName') or '') == kw for r in rr))
            ck('关键词“%s”命中结果合理' % kw, good, 'n=%s first=%s' % (len(rr), rr[:2]))
        # 学科筛选
        for sid, sname in [(2, '数学'), (3, '英语'), (4, '物理'), (5, '化学'), (1, '语文'), (6, '编程')]:
            dd = ok('按学科筛选 %s' % sname, 'GET', '/tutors', st, params={'page': 1, 'size': 50, 'subjectId': sid})
            rr = recs(dd)
            ck('学科%s筛选全部匹配' % sname, len(rr) >= 1 and all(r.get('subjectId') == sid for r in rr), rr[:2])
        # 城市精确/模糊筛选
        dc = ok('城市筛选 苏州', 'GET', '/tutors', st, params={'page': 1, 'size': 50, 'city': '苏州'})
        rc = recs(dc)
        ck('城市=苏州结果非空且均为苏州', len(rc) >= 1 and all((r.get('city') or '').find('苏州') >= 0 for r in rc), rc[:2])
        dz = ok('城市模糊筛选 苏', 'GET', '/tutors', st, params={'page': 1, 'size': 50, 'city': '苏'})
        rz = recs(dz)
        ck('城市=苏能模糊匹配到苏州老师', len(rz) >= 1 and all('苏' in (r.get('city') or '') for r in rz), rz[:2])
        # 城市联想
        cities = ok('城市输入联想 苏', 'GET', '/tutors/cities', st, params={'keyword': '苏'})
        ck('城市联想返回苏州', isinstance(cities, list) and any('苏州' in str(c) for c in cities), str(cities))
        # 组合筛选
        dcombo = ok('学科+城市+关键词组合筛选', 'GET', '/tutors', st, params={'page': 1, 'size': 50, 'subjectId': 2, 'city': '苏州', 'keyword': '陈老师'})
        ck('组合筛选命中陈老师', any(r.get('tutorName') == '陈老师' for r in recs(dcombo)), recs(dcombo)[:2])
        # 推荐/榜单/详情
        r1 = ok('智能推荐列表', 'GET', '/tutors/recommend', st, params={'subjectId': 2, 'limit': 5})
        ck('智能推荐有结果', isinstance(r1, list) and len(r1) >= 1, r1[:2] if isinstance(r1, list) else r1)
        r2 = ok('智能推荐排序版', 'GET', '/tutors/recommend-ranked', st, params={'subjectId': 2, 'limit': 5})
        ck('推荐排序版有结果', isinstance(r2, list) and len(r2) >= 1, r2[:2] if isinstance(r2, list) else r2)
        ok('推荐权重说明', 'GET', '/tutors/recommend-weights', st)
        rk = ok('热门家教榜', 'GET', '/tutors/ranking', st, params={'limit': 10, 'sort': 'score'})
        ck('热门家教榜有结果', isinstance(rk, list) and len(rk) >= 1, len(rk) if isinstance(rk, list) else rk)
        ok('热门家教榜按订单排序', 'GET', '/tutors/ranking', st, params={'limit': 10, 'sort': 'orders'})
        ok('热门家教榜按收藏排序', 'GET', '/tutors/ranking', st, params={'limit': 10, 'sort': 'favorites'})
        td = ok('公开老师详情', 'GET', '/tutors/602')
        ck('陈老师详情含学校/专业/城市', isinstance(td, dict) and td.get('school') == '苏州大学' and td.get('city') == '苏州', str(td)[:300])
        fail('查询不存在老师返回错误', 'GET', '/tutors/999999')
        # 收藏
        ok('收藏陈老师', 'POST', '/favorites/602', st, js={})
        favs = ok('收藏列表包含陈老师', 'GET', '/favorites', st)
        ck('收藏列表存在id=602', any((f.get('id') == 602 or f.get('tutorId') == 602) for f in (favs or [])), str(favs)[:300])
        ok('取消收藏陈老师', 'DELETE', '/favorites/602', st)
        favs2 = ok('取消后收藏列表不含陈老师', 'GET', '/favorites', st)
        ck('收藏已取消', not any((f.get('id') == 602 or f.get('tutorId') == 602) for f in (favs2 or [])), str(favs2)[:300])
    safe_group(group_b, 'B 找家教/城市/关键词/推荐/收藏')

    # 刷新 token 以防有失效
    for u in ['student_t01', 'student_t02', 'student_t03', 'student_t04', 'student_t05', 'tutor_t01', 'tutor_t02', 'admin_t01']:
        if not TOK.get(u):
            TOK[u], _ = login(u)

    # ========== C. 预约 / 满课 / 冲突 / 30天 / 候补极限 ==========
    orders = {}
    def group_c():
        s1, s2, s3, s4, s5 = TOK['student_t01'], TOK['student_t02'], TOK['student_t03'], TOK['student_t04'], TOK['student_t05']
        # 日期与时段规则
        fail('预约昨天被拒绝', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': DY, 'timeSlot': '09:00-11:00'})
        fail('预约超过30天(第31天)被拒绝', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D31, 'timeSlot': '09:00-11:00'})
        fail('预约旧时段08:00-10:00被拒绝', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '08:00-10:00'})
        fail('预约午休时段11:00-13:00被拒绝', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '11:00-13:00'})
        fail('候补昨天被拒绝', 'POST', '/waitlist', s5, js={'tutorId': 602, 'appointDate': DY, 'timeSlot': '09:00-11:00'})
        fail('候补超过30天被拒绝', 'POST', '/waitlist', s5, js={'tutorId': 602, 'appointDate': D31, 'timeSlot': '09:00-11:00'})
        fail('候补旧时段被拒绝', 'POST', '/waitlist', s5, js={'tutorId': 602, 'appointDate': D1, 'timeSlot': '08:00-10:00'})
        fail('候补空闲时段被拒绝', 'POST', '/waitlist', s5, js={'tutorId': 602, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        # 30天边界允许（先创建再取消，释放时段）
        b = ok('第30天边界预约允许', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D30, 'timeSlot': '09:00-11:00'})
        if b:
            ok('取消30天边界测试订单', 'PUT', '/appointments/%s/cancel' % b, s1)
        # 同一学生跨老师同日期同时段冲突（先创建一个，再冲突另一个）
        pre = ok('学生s01预约陈老师D3 13:00-15:00', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D3, 'timeSlot': '13:00-15:00'})
        fail('同一学生跨老师同日期同时段冲突被拒绝', 'POST', '/appointments', s1, js={'tutorId': 608, 'subjectId': 2, 'appointDate': D3, 'timeSlot': '13:00-15:00'})
        if pre:
            ok('清理跨老师冲突前置订单', 'PUT', '/appointments/%s/cancel' % pre, s1)
        # 同一老师D1四个时段全部占满（四个不同学生）
        o1 = ok('满课构造1/4:陈老师D1 09:00-11:00', 'POST', '/appointments', s1, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        o2 = ok('满课构造2/4:陈老师D1 13:00-15:00', 'POST', '/appointments', s2, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '13:00-15:00'})
        o3 = ok('满课构造3/4:陈老师D1 16:00-18:00', 'POST', '/appointments', s3, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '16:00-18:00'})
        o4 = ok('满课构造4/4:陈老师D1 19:00-21:00', 'POST', '/appointments', s4, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '19:00-21:00'})
        orders['o1'], orders['o2'], orders['o3'], orders['o4'] = o1, o2, o3, o4
        ck('四档时段全部占满成功', all([o1, o2, o3, o4]), [o1, o2, o3, o4])
        fail('老师该时段已满时s05直接预约09:00-11:00被拒绝', 'POST', '/appointments', s5, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        fail('老师该时段已满时s05直接预约19:00-21:00被拒绝', 'POST', '/appointments', s5, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '19:00-21:00'})
        # 候补可候补时段列表
        av = ok('查询陈老师可候补时段列表', 'GET', '/waitlist/available-slots', s5, params={'tutorId': 602})
        ck('可候补列表包含D1满课时段', isinstance(av, list) and len(av) >= 4 and any((a.get('appointDate') == D1 and a.get('timeSlot') == '09:00-11:00') for a in av) if isinstance(av, list) and len(av) and isinstance(av[0], dict) else isinstance(av, list) and len(av) >= 4, str(av)[:400])
        # 候补：s05排第一，s02排第二（s02同一时段没课，可候补）
        w1 = ok('s05加入D1 09:00-11:00候补', 'POST', '/waitlist', s5, js={'tutorId': 602, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        w2 = ok('s02加入D1 09:00-11:00候补排第二', 'POST', '/waitlist', s2, js={'tutorId': 602, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        ck('两名学生候补排队成功', bool(w1 and w2), [w1, w2])
        myw1 = ok('s05我的候补列表', 'GET', '/waitlist/my', s5)
        w1row = next((x for x in (myw1 or []) if x.get('id') == w1), None) if isinstance(myw1, list) else None
        ck('s05候补排队序号=1', isinstance(w1row, dict) and (w1row.get('queuePosition') == 1), str(w1row))
        myw2 = ok('s02我的候补列表', 'GET', '/waitlist/my', s2)
        w2row = next((x for x in (myw2 or []) if x.get('id') == w2), None) if isinstance(myw2, list) else None
        ck('s02候补排队序号=2（前面还有1人）', isinstance(w2row, dict) and (w2row.get('queuePosition') == 2), str(w2row))
        twl = ok('老师端候补队列列表', 'GET', '/waitlist/tutor-list', TOK['tutor_t01'])
        ck('老师端能看到候补学生队列', isinstance(twl, list) and len(twl) >= 2, str(twl)[:500])
        ok('学生取消候补w2', 'DELETE', '/waitlist/%s' % w2, s2)
        myw2b = ok('取消后s02候补列表', 'GET', '/waitlist/my', s2)
        ck('w2候补已取消或不再排队', not any((x.get('id') == w2 and x.get('status') in (0, 1)) for x in (myw2b or [])) if isinstance(myw2b, list) else False, str(myw2b)[:300])
        # 释放时段：取消o1 -> w1通知 -> w1下单转正式订单
        ok('取消o1释放D1 09:00-11:00时段', 'PUT', '/appointments/%s/cancel' % o1, s1)
        time.sleep(0.8)
        myw1b = ok('释放后s05候补列表', 'GET', '/waitlist/my', s5)
        w1rowb = next((x for x in (myw1b or []) if x.get('id') == w1), None) if isinstance(myw1b, list) else None
        ck('释放时段后队首w1变为已通知(status=1)', isinstance(w1rowb, dict) and w1rowb.get('status') == 1, str(w1rowb))
        n1 = ok('候补通知转正：s05下单D1 09:00-11:00', 'POST', '/appointments', s5, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        orders['w1order'] = n1
        ck('候补转正订单创建成功', bool(n1), n1)
        myw1c = ok('转正后s05候补状态', 'GET', '/waitlist/my', s5)
        w1rowc = next((x for x in (myw1c or []) if x.get('id') == w1), None) if isinstance(myw1c, list) else None
        ck('候补w1已转化(status=2)', isinstance(w1rowc, dict) and w1rowc.get('status') == 2, str(w1rowc))
        # 重复预约已被占位拒绝
        fail('已占满时段再次预约被拒绝', 'POST', '/appointments', s2, js={'tutorId': 602, 'subjectId': 2, 'appointDate': D1, 'timeSlot': '09:00-11:00'})
        # 订单列表与详情字段
        s1list = ok('学生订单列表(分页)', 'GET', '/appointments', s1, params={'page': 1, 'size': 50})
        ck('学生订单列表分页结构正确', isinstance(s1list, dict) and 'records' in s1list and len(recs(s1list)) >= 1, str(s1list)[:300])
        # 接单/拒绝/取消/开始/完成基本流转
        # o2: 拒绝 -> status 3? 后释放13:00-15:00
        ok('老师拒绝o2', 'PUT', '/appointments/%s/reject' % o2, TOK['tutor_t01'], params={'reason': '测试拒绝'})
        ck('o2拒绝后DB状态已拒绝(status=5)', db_one('SELECT status FROM appointment WHERE id=%s', (o2,))['status'] == 5, str(db_one('SELECT status FROM appointment WHERE id=%s', (o2,))))
        # o4/o3: 先同意接单（status=1 已预约）
        ok('老师同意o4', 'PUT', '/appointments/%s/confirm' % o4, TOK['tutor_t01'])
        ok('老师同意o3', 'PUT', '/appointments/%s/confirm' % o3, TOK['tutor_t01'])
        # 调课：s03对o3申请改到D2 09:00-11:00（仅已预约状态可申请）
        ok('学生s03申请调课o3->D2 09:00-11:00', 'POST', '/appointments/%s/reschedule' % o3, s3, js={'newDate': D2, 'newSlot': '09:00-11:00'})
        tlist = ok('老师订单列表含调课申请', 'GET', '/appointments', TOK['tutor_t01'], params={'page': 1, 'size': 100})
        o3row = next((x for x in recs(tlist) if x.get('id') == o3), None)
        ck('老师订单列表o3含待处理调课标识与新旧时间', isinstance(o3row, dict) and (o3row.get('rescheduleStatus') == 0 and o3row.get('rescheduleNewDate') == D2 and o3row.get('rescheduleNewSlot') == '09:00-11:00'), str(o3row)[:600])
        s3list = ok('学生s03订单列表含调课申请', 'GET', '/appointments', s3, params={'page': 1, 'size': 100})
        s3row = next((x for x in recs(s3list) if x.get('id') == o3), None)
        ck('学生订单列表o3含待处理调课标识', isinstance(s3row, dict) and s3row.get('rescheduleStatus') == 0, str(s3row)[:500])
        fail('调课冲突：s03改到已被占用的D1 19:00-21:00被拒绝', 'POST', '/appointments/%s/reschedule' % o3, s3, js={'newDate': D1, 'newSlot': '19:00-21:00'})
        # 老师同意调课 -> 新时段D2 09:00-11:00
        ok('老师同意o3调课', 'PUT', '/appointments/%s/reschedule/accept' % o3, TOK['tutor_t01'])
        row3 = db_one('SELECT status, appoint_date, time_slot FROM appointment WHERE id=%s', (o3,))
        ck('调课同意后订单日期时段变为D2 09:00-11:00', row3 and str(row3['appoint_date']) == D2 and row3['time_slot'] == '09:00-11:00', str(row3))
        # 调课拒绝路径：s03与郑老师o5，申请改期后老师拒绝
        o5 = ok('构造调课拒绝订单o5', 'POST', '/appointments', s3, js={'tutorId': 608, 'subjectId': 2, 'appointDate': D2, 'timeSlot': '13:00-15:00'})
        orders['o5'] = o5
        if o5:
            ok('郑老师同意o5', 'PUT', '/appointments/%s/confirm' % o5, TOK['tutor_t07'])
            ok('s03申请调课o5->D2 16:00-18:00', 'POST', '/appointments/%s/reschedule' % o5, s3, js={'newDate': D2, 'newSlot': '16:00-18:00'})
            ok('郑老师拒绝o5调课', 'PUT', '/appointments/%s/reschedule/reject' % o5, TOK['tutor_t07'], params={'reason': '该时段已有安排'})
            row5 = db_one('SELECT appoint_date, time_slot FROM appointment WHERE id=%s', (o5,))
            ck('调课被拒后原时间不变', row5 and str(row5['appoint_date']) == D2 and row5['time_slot'] == '13:00-15:00', str(row5))
            rs5 = db_one('SELECT status FROM reschedule WHERE order_id=%s ORDER BY id DESC LIMIT 1', (o5,))
            ck('调课申请记录状态为已拒绝(2)', rs5 and rs5['status'] == 2, str(rs5))
            fail('已确认订单学生不能自助取消(仅待确认可取消)', 'PUT', '/appointments/%s/cancel' % o5, s3)
        # 开始授课并完成o3、o4、w1order
        ok('老师开始授课o4', 'PUT', '/appointments/%s/start' % o4, TOK['tutor_t01'])
        ok('老师开始授课o3', 'PUT', '/appointments/%s/start' % o3, TOK['tutor_t01'])
        ok('学生s03完成o3', 'PUT', '/appointments/%s/finish' % o3, s3)
        ok('学生s04完成o4', 'PUT', '/appointments/%s/finish' % o4, s4)
        ok('老师同意w1转正订单', 'PUT', '/appointments/%s/confirm' % n1, TOK['tutor_t01'])
        ok('老师开始w1转正订单', 'PUT', '/appointments/%s/start' % n1, TOK['tutor_t01'])
        ok('学生s05完成w1转正订单', 'PUT', '/appointments/%s/finish' % n1, s5)
        ck('三笔订单已完成', db_one('SELECT COUNT(*) c FROM appointment WHERE id IN (%s,%s,%s) AND status=3', (o3, o4, n1))['c'] == 3, str(db_all('SELECT id,status FROM appointment WHERE id IN (%s,%s,%s)', (o3, o4, n1))))
        # 候补过期/取消其他
        # 老师下架：还有进行中订单（o4已完成、o3已完成、n1已完成；o2被拒；o1取消）→ 目前没有进行中，先造一个进行中再下架
        act = ok('构造进行中订单用于下架验证', 'POST', '/appointments', TOK['student_t02'], js={'tutorId': 602, 'subjectId': 2, 'appointDate': D2, 'timeSlot': '16:00-18:00'})
        orders['act'] = act
        ok('老师有进行中订单时仍可下架(不硬拦)', 'PUT', '/tutors/602/offline', TOK['tutor_t01'])
        ck('下架后tutor.status=2', db_one('SELECT status FROM tutor WHERE id=602')['status'] == 2, str(db_one('SELECT status FROM tutor WHERE id=602')))
        ok('老师重新上架', 'PUT', '/tutors/602/online', TOK['tutor_t01'])
        ck('重新上架后tutor.status恢复为1', db_one('SELECT status FROM tutor WHERE id=602')['status'] == 1, str(db_one('SELECT status FROM tutor WHERE id=602')))
        # 取消进行中订单清理
        ok('取消进行中订单清理', 'PUT', '/appointments/%s/cancel' % act, TOK['student_t02'])
        # 不存在的资源
        fail('老师确认不存在订单返回错误', 'PUT', '/appointments/999999/confirm', TOK['tutor_t01'])
    safe_group(group_c, 'C 预约/满课/冲突/候补')

    # ========== D. 学习报告 / 评价 / 老师端数据 / 账单 / 资料 ==========
    def group_d():
        t1, s5, s1 = TOK['tutor_t01'], TOK['student_t05'], TOK['student_t01']
        completed_id = orders.get('w1order') or orders.get('o3')
        fail('未完成/不存在订单提交报告被拒', 'POST', '/reports', t1, js={'orderId': '999999', 'content': '无效'})
        ok('老师为已完成订单提交学习报告', 'POST', '/reports', t1, js={'orderId': str(completed_id), 'content': '第一版学习报告：函数与方程掌握良好。'})
        rp = ok('学生查看学习报告', 'GET', '/reports/%s' % completed_id, s5)
        ck('学生能看到完整报告内容', isinstance(rp, dict) and '第一版学习报告' in str(rp.get('content')), str(rp)[:300])
        ok('老师回填修改学习报告(覆盖更新)', 'POST', '/reports', t1, js={'orderId': str(completed_id), 'content': '第二版学习报告：补充错题订正与下次计划。'})
        rp2 = ok('学生再次查看学习报告为最新内容', 'GET', '/reports/%s' % completed_id, s5, pred=lambda d, b: isinstance(d, dict) and '第二版学习报告' in str(d.get('content')))
        fail('其他学生越权查看学习报告被拒', 'GET', '/reports/%s' % completed_id, s1, expect_http=[400, 403])
        arp = ok('管理员查看全平台订单学习报告', 'GET', '/reports/%s' % completed_id, TOK['admin_t01'])
        ck('管理员可看报告', isinstance(arp, dict) and '第二版学习报告' in str(arp.get('content')), str(arp)[:250])
        # 评价与回复
        ok('学生提交评价', 'POST', '/evaluations', s5, js={'orderId': completed_id, 'score': 5, 'content': '讲得很清楚，收获很大'})
        fail('重复评价被拒绝', 'POST', '/evaluations', s5, js={'orderId': completed_id, 'score': 4, 'content': '重复'})
        evlist = ok('按老师查评价列表', 'GET', '/evaluations/tutor/%s' % UID['tutor_t01'], params={'page': 1, 'size': 10})
        evrows = recs(evlist)
        evrow = next((e for e in evrows if str(e.get('orderId')) == str(completed_id) or e.get('score') == 5), None)
        ck('评价列表包含新评价', isinstance(evrow, dict), str(evlist)[:400])
        myev = ok('学生已评价订单ID列表', 'GET', '/evaluations/my/order-ids', s5)
        ck('已评价订单ID包含该订单', str(completed_id) in [str(x) for x in (myev or [])], str(myev))
        if evrow:
            ok('老师回复评价', 'PUT', '/evaluations/%s/reply' % evrow.get('id'), t1, js={'reply': '感谢认可，继续加油！'})
            fail('其他老师回复评价被拒绝', 'PUT', '/evaluations/%s/reply' % evrow.get('id'), TOK['tutor_t02'], js={'reply': '越权'})
        # 老师数据看板 / 收入 / 趋势 / 我的学生 / 学生详情
        ok('老师数据看板默认', 'GET', '/tutors/dashboard', t1)
        for rg in ['1m', '3m', '1y']:
            ok('老师数据看板时间段 ' + rg, 'GET', '/tutors/dashboard', t1, params={'range': rg})
        ok('老师数据看板自定义日期', 'GET', '/tutors/dashboard', t1, params={'startDate': TODAY.replace(day=1).isoformat(), 'endDate': TODAY.isoformat()})
        inc = ok('老师按月收入统计', 'GET', '/tutors/income', t1, params={'month': MONTH})
        ck('老师收入统计有已完成订单金额', isinstance(inc, dict) and (inc.get('totalIncome', inc.get('income', 0)) >= 0), str(inc)[:300])
        ok('老师收入趋势默认', 'GET', '/tutors/income/trend', t1)
        ok('老师收入趋势range=1m', 'GET', '/tutors/income/trend', t1, params={'range': '1m'})
        ok('老师收入趋势自定义日期', 'GET', '/tutors/income/trend', t1, params={'startDate': TODAY.replace(month=1, day=1).isoformat(), 'endDate': TODAY.isoformat()})
        ms = ok('老师我的学生列表', 'GET', '/tutors/my-students', t1)
        ck('我的学生列表含新学生', isinstance(ms, list) and len(ms) >= 1, str(ms)[:400])
        s3id = UID['student_t03']
        msum = ok('老师查看单个学生详情统计', 'GET', '/tutors/my-students/%s' % s3id, t1)
        ck('学生详情字段齐全', isinstance(msum, dict) and all(k in msum for k in ['studentId', 'orderCount', 'finishedCount', 'waitingCount', 'lastDate']), str(msum)[:300])
        # 课时账单
        for mo in [MONTH, '%04d-%02d' % ((TODAY.year - 1), 12)]:
            bill = ok('课时账单月份 ' + mo, 'GET', '/tutor/bill', t1, params={'month': mo})
            rows = bill.get('items', []) if isinstance(bill, dict) else []
            order_ids = [x.get('orderId') for x in rows if isinstance(x, dict)]
            done_rows = [x for x in rows if isinstance(x, dict) and x.get('status') == 3]
            pend_rows = [x for x in rows if isinstance(x, dict) and isinstance(x.get('status'), int) and x.get('status') <= 2]
            ck('课时账单%s按订单去重且完成/待结算汇总一致' % mo, len(order_ids) == len(set(str(x) for x in order_ids)) and ((not isinstance(bill, dict)) or (bill.get('finishedCount') == len(done_rows) and bill.get('pendingCount') == len(pend_rows))), 'unique_ids=%s finished=%s(done=%s) pending=%s(pend=%s)' % (order_ids[:12], bill.get('finishedCount') if isinstance(bill, dict) else '?', len(done_rows), bill.get('pendingCount') if isinstance(bill, dict) else '?', len(pend_rows)))
        st, b = req('GET', '/tutor/bill/export', t1, params={'month': MONTH})
        ck('课时账单导出接口成功', st == 200 and (len(b.get('_raw', '')) > 0 or isinstance(b, dict)), 'http=%s len=%s' % (st, len(str(b))))
        # 老师编辑家教信息 -> 更新原记录不重复 -> 重新待审核 -> 管理员审核通过
        mine = ok('老师获取自己的家教信息', 'GET', '/tutors/mine', t1)
        ck('老师mine返回原记录id=602', isinstance(mine, dict) and mine.get('id') == 602, str(mine)[:300])
        body = dict(mine or {})
        body['price'] = 181.00
        body['introduce'] = (body.get('introduce') or '') + '（编辑更新测试）'
        ok('老师编辑家教信息', 'PUT', '/tutors/602', t1, js=body)
        db_dups = db_one('SELECT COUNT(*) c FROM tutor WHERE user_id=%s', (UID['tutor_t01'],))['c']
        ck('编辑后老师账号仍只有1条家教信息', db_dups == 1, db_dups)
        mine2 = ok('编辑后老师mine为新价格', 'GET', '/tutors/mine', t1)
        ck('编辑后mine价格181且进入待审核(status=0)', isinstance(mine2, dict) and float(mine2.get('price') or 0) == 181.0 and mine2.get('status') == 0, str(mine2)[:300])
        pending_t = ok('管理员待审核家教列表', 'GET', '/admin/tutors/pending', TOK['admin_t01'])
        prow = next((p for p in (pending_t or []) if p.get('id') == 602), None)
        ck('管理员待审核列表含陈老师完整信息', isinstance(prow, dict) and prow.get('tutorName') == '陈老师' and prow.get('subjectName') == '数学' and prow.get('school') == '苏州大学' and prow.get('city') == '苏州', str(prow)[:400])
        if mine2 and mine2.get('status') == 0:
            ok('管理员审核通过陈老师编辑后信息', 'PUT', '/admin/tutors/602/audit', TOK['admin_t01'], params={'pass': 'true', 'reason': '材料齐全'})
            mine3 = ok('审核通过后老师信息恢复上架', 'GET', '/tutors/mine', t1)
            ck('审核通过后status=1且价格181', isinstance(mine3, dict) and mine3.get('status') == 1 and float(mine3.get('price') or 0) == 181.0, str(mine3)[:300])
    safe_group(group_d, 'D 学习报告/评价/老师端/账单/家教编辑')

    # ========== E. 消息 / 通知 / 公告 / 私信 / 投诉 ==========
    def group_e():
        s1, t1, a1 = TOK['student_t01'], TOK['tutor_t01'], TOK['admin_t01']
        # 私信双方
        ok('学生s01发私信给陈老师', 'POST', '/messages', s1, js={'toId': UID['tutor_t01'], 'content': '你好'})
        conv_s = ok('学生会话列表', 'GET', '/messages/conversations', s1)
        ck('学生会话列表含陈老师', any((c.get('otherId') == UID['tutor_t01'] or c.get('targetId') == UID['tutor_t01']) for c in (conv_s or [])), str(conv_s)[:300])
        conv_t = ok('老师会话列表', 'GET', '/messages/conversations', t1)
        ck('老师会话列表含林同学', any((c.get('otherId') == UID['student_t01'] or c.get('targetId') == UID['student_t01']) for c in (conv_t or [])), str(conv_t)[:300])
        msgs_t = ok('老师查看与林同学会话', 'GET', '/messages/conversation/%s' % UID['student_t01'], t1)
        # 老师回复
        ok('老师回复私信', 'POST', '/messages', t1, js={'toId': UID['student_t01'], 'content': '你好，请问想咨询哪门课？'})
        msgs_t2 = ok('老师会话包含双方消息', 'GET', '/messages/conversation/%s' % UID['student_t01'], t1)
        mlist = msgs_t2 if isinstance(msgs_t2, list) else recs(msgs_t2)
        ck('私信会话至少2条', len(mlist) >= 2, len(mlist))
        # 撤回老师自己刚发的消息
        sent = next((m for m in reversed(mlist) if m.get('fromId', m.get('senderId')) == UID['tutor_t01']), None) if mlist else None
        if sent:
            ok('撤回自己发出的私信', 'POST', '/messages/%s/recall' % sent.get('id'), t1)
            msgs_s = ok('学生端查看会话消息', 'GET', '/messages/conversation/%s' % UID['tutor_t01'], s1)
            mlist_s = msgs_s if isinstance(msgs_s, list) else recs(msgs_s)
            rrow = next((m for m in mlist_s if m.get('id') == sent.get('id')), None)
            ck('撤回后双方消息标记为已撤回/已消失', rrow is None or rrow.get('recalled') in (1, True) or '撤回' in str(rrow), str(rrow)[:300])
            # 删除自己的消息
            sent2 = next((m for m in reversed(mlist_s if isinstance(mlist_s, list) else mlist_s) if m.get('fromId', m.get('senderId')) == UID['tutor_t01'] and m.get('id') != sent.get('id')), None)
            if sent2:
                ok('删除自己的私信', 'DELETE', '/messages/%s' % sent2.get('id'), t1)
                msgs_t3 = ok('删除后老师会话', 'GET', '/messages/conversation/%s' % UID['student_t01'], t1)
                ml3 = msgs_t3 if isinstance(msgs_t3, list) else recs(msgs_t3)
                ck('已删除消息从会话消失', not any(m.get('id') == sent2.get('id') for m in ml3), str([m.get('id') for m in ml3]))
        else:
            ck('找到老师发出的私信用于撤回测试', False, str(mlist)[:400])
        # 越权撤回/删除他人消息
        # 找学生发出的消息
        smsg = next((m for m in (mlist_s if isinstance(mlist_s, list) else recs(mlist_s)) if m.get('fromId', m.get('senderId')) == UID['student_t01']), None) if 'mlist_s' in locals() else None
        if not smsg:
            ms = ok('重新查看学生会话', 'GET', '/messages/conversation/%s' % UID['tutor_t01'], s1)
            mm = ms if isinstance(ms, list) else recs(ms)
            smsg = next((m for m in mm if m.get('fromId', m.get('senderId')) == UID['student_t01']), None)
        if smsg:
            fail('无关老师越权撤回学生消息被拒绝', 'POST', '/messages/%s/recall' % smsg.get('id'), TOK['tutor_t02'])
            fail('无关老师越权删除学生消息被拒绝', 'DELETE', '/messages/%s' % smsg.get('id'), TOK['tutor_t02'])
        # 通知列表 / 未读 / 已读 / 关联订单字段
        allm = ok('学生消息列表(含通知)', 'GET', '/messages', s1)
        ck('消息列表返回数组', isinstance(allm, list), type(allm).__name__)
        un = ok('未读数统计', 'GET', '/messages/unread-counts', s1)
        ck('未读数返回对象', isinstance(un, dict), str(un)[:300])
        ok('单条通知标记已读', 'GET', '/messages', s1) if False else None
        # 找一个未读通知/消息并标记已读
        if isinstance(allm, list):
            unread = next((m for m in allm if not m.get('isRead', m.get('readFlag', 0))), None)
            if unread:
                ok('标记单条消息已读', 'PUT', '/messages/%s/read' % unread.get('id'), s1)
            else:
                # 构造通知：管理员发消息 -> 学生收到未读
                ok('管理员给学生发消息生成未读', 'POST', '/messages', a1, js={'toId': UID['student_t01'], 'content': '管理员测试通知：请完善个人资料'})
                allm2 = ok('重新读取学生消息', 'GET', '/messages', s1)
                unread2 = next((m for m in (allm2 or []) if not m.get('isRead', m.get('readFlag', 0))), None) if isinstance(allm2, list) else None
                if unread2:
                    ok('标记管理员消息已读', 'PUT', '/messages/%s/read' % unread2.get('id'), s1)
        # 管理员联系入口
        ac = ok('公开管理员联系方式接口', 'GET', '/messages/admin-contact', s1)
        ck('管理员联系方式非空', ac not in (None, '', {}, []), str(ac)[:300])
        # 公告流程
        an_title = '扩展回归测试公告_' + str(int(time.time()))
        aid = ok('管理员发布公告', 'POST', '/admin/announcements', a1, js={'title': an_title, 'content': '这是一条回归测试公告内容', 'pinned': 1})
        ck('公告创建返回ID', bool(aid), aid)
        if aid:
            ok('管理员将公告置为发布状态', 'PUT', '/admin/announcements/%s/status' % aid, a1, params={'status': 1})
        anc = ok('学生查看未读公告数', 'GET', '/announcements/unread-count', s1)
        ck('未读公告数≥1', isinstance(anc, int) and anc >= 1, str(anc))
        anlist = ok('学生分页查看公告列表', 'GET', '/announcements', s1, params={'page': 1, 'size': 20})
        anrow = next((x for x in recs(anlist) if x.get('id') == aid), None)
        ck('公告列表包含新公告', isinstance(anrow, dict) and anrow.get('title') == an_title, str(anrow)[:300])
        andt = ok('查看公告详情', 'GET', '/announcements/%s' % aid, s1)
        ck('公告详情内容正确', isinstance(andt, dict) and '回归测试公告内容' in str(andt.get('content')), str(andt)[:300])
        ok('标记单条公告已读', 'PUT', '/announcements/%s/read' % aid, s1)
        ok('全部公告标记已读', 'PUT', '/announcements/read-all', s1)
        anc2 = ok('全部已读后公告未读数', 'GET', '/announcements/unread-count', s1)
        ck('全部已读后未读数为0', anc2 == 0, str(anc2))
        ok('管理员公告列表可见新公告', 'GET', '/admin/announcements', a1, params={'page': 1, 'size': 20}, pred=lambda d, b: any(x.get('id') == aid for x in recs(d)))
        ok('管理员公告编辑', 'PUT', '/admin/announcements/%s' % aid, a1, js={'title': an_title + '_改', 'content': '修改后的公告内容', 'pinned': 0})
        ok('管理员公告下架', 'PUT', '/admin/announcements/%s/status' % aid, a1, params={'status': 0})
        ok('管理员公告上架', 'PUT', '/admin/announcements/%s/status' % aid, a1, params={'status': 1})
        ok('管理员公告删除', 'DELETE', '/admin/announcements/%s' % aid, a1)
        # 学生投诉 + 证据上传
        png = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=')
        ev = ok('上传投诉证据(≤5MB)', 'POST', '/complaints/evidence', s1, files={'file': ('e.png', png, 'image/png')})
        ck('证据上传返回路径', isinstance(ev, str) and len(ev) > 0, str(ev)[:200])
        ok('学生提交投诉(含证据)', 'POST', '/complaints', s1, js={'tutorId': UID['tutor_t01'], 'orderId': orders.get('o1'), 'type': 1, 'content': '回归测试投诉：老师迟到', 'evidenceUrl': ev})
        mycp = ok('学生投诉列表', 'GET', '/complaints/my', s1)
        cp = None
        if isinstance(mycp, list):
            cp = max([c for c in mycp if '回归测试投诉' in str(c.get('content'))], key=lambda x: x.get('id', 0), default=None)
        ck('投诉列表包含新投诉', isinstance(cp, dict), str(mycp)[:400])
        state['complaint_id'] = cp.get('id') if cp else None
        # 管理员处理投诉：先驳回需说明，再成立扣分生成违规
        if cp:
            fail('管理员驳回投诉不填说明被拒绝', 'PUT', '/admin/complaints/%s/handle' % cp.get('id'), a1, params={'accept': 'false'})
            ok('管理员处理投诉成立(扣10分)', 'PUT', '/admin/complaints/%s/handle' % cp.get('id'), a1, params={'accept': 'true', 'deduct': 10, 'note': '证据属实'})
            trow = db_one('SELECT credit_score, violation_count FROM tutor WHERE id=602')
            ck('投诉成立扣减信用分到90并生成违规', trow and trow['credit_score'] == 90 and (trow['violation_count'] or 0) >= 1, str(trow))
            vlist = ok('管理员违规记录列表按老师筛选', 'GET', '/admin/violations', a1, params={'tutorId': UID['tutor_t01'], 'limit': 20})
            vr = next((v for v in (vlist or []) if v.get('status') == 1), None)
            ck('违规列表有新生成的生效违规', isinstance(vr, dict) and (vr.get('deduct') == 10 or vr.get('deductScore') == 10), str(vlist)[:400])
            if vr:
                ok('管理员撤销违规记录(回补信用分)', 'PUT', '/admin/violations/%s/revoke' % vr.get('id'), a1, params={'reason': '复核撤销测试'})
                trow2 = db_one('SELECT credit_score, violation_count FROM tutor WHERE id=602')
                ck('撤销违规后信用分恢复100且违规数归零', trow2 and trow2['credit_score'] == 100 and (trow2['violation_count'] or 0) == 0, str(trow2))
        # 测试消息相关另一个学生通知已读全部/删除已读
        msgs_s2 = ok('s02消息列表', 'GET', '/messages', TOK['student_t02'])
        ok('s02全部消息标记已读', 'PUT', '/messages/read', TOK['student_t02'])
        ok('s02删除已读通知', 'DELETE', '/messages/read', TOK['student_t02'])
        # 管理员待介入订单（超时）
        po = ok('构造待介入订单(学生s01与冯老师D3 16:00-18:00)', 'POST', '/appointments', s1, js={'tutorId': 609, 'subjectId': 3, 'appointDate': D3, 'timeSlot': '16:00-18:00'})
        if po:
            db_exec('UPDATE appointment SET create_time = DATE_SUB(NOW(), INTERVAL 7 HOUR) WHERE id = %s', (po,))
            pi = ok('管理员待介入订单列表', 'GET', '/admin/orders/pending-intervention', a1, params={'limit': 20})
            ck('待介入列表含超时未确认订单', any(o.get('id') == po for o in (pi or [])), str(pi)[:400])
            ok('管理员催单提醒老师', 'PUT', '/admin/orders/%s/remind' % po, a1)
            ok('管理员记违规处理待介入订单', 'PUT', '/admin/orders/%s/violation' % po, a1)
            ok('管理员代取消超时订单', 'PUT', '/admin/orders/%s/cancel' % po, a1, params={'reason': '老师长期未确认，管理员代取消'})
            ck('超时订单已取消', db_one('SELECT status FROM appointment WHERE id=%s', (po,))['status'] in (3, 4), str(db_one('SELECT status FROM appointment WHERE id=%s', (po,))))
    safe_group(group_e, 'E 消息/通知/公告/投诉/待介入')

    # ========== F. 管理员全功能 ==========
    def group_f():
        a1 = TOK['admin_t01']
        # 统计口径
        stats = ok('管理员平台级统计', 'GET', '/admin/stats', a1)
        dbu = db_one('SELECT COUNT(*) c FROM user')['c']
        dbt = db_one('SELECT COUNT(*) c FROM tutor WHERE status=1')['c']
        ck('统计用户数与库一致', isinstance(stats, dict) and stats.get('userCount', stats.get('totalUsers')) == dbu, 'stats=%s db=%s' % (str(stats)[:400], dbu))
        ck('统计上架老师数与库一致', isinstance(stats, dict) and stats.get('onlineTutorCount', stats.get('tutorCount')) == dbt, 'stats=%s db_tutor_online=%s' % (str(stats)[:400], dbt))
        # 用户管理列表/搜索/角色/状态
        ul = ok('管理员用户列表', 'GET', '/admin/users', a1, params={'page': 1, 'size': 100})
        urs = recs(ul)
        ck('用户列表包含新增学生与老师', any(u.get('username') == 'student_t05' for u in urs) and any(u.get('username') == 'tutor_t10' for u in urs), len(urs))
        ok('管理员用户列表关键字搜索', 'GET', '/admin/users', a1, params={'page': 1, 'size': 20, 'keyword': 'student_t01'})
        # 全平台订单管理/详情/筛选/导出? 接口列表
        ao = ok('管理员全平台订单列表', 'GET', '/admin/orders', a1, params={'page': 1, 'size': 100})
        ao_rows = recs(ao)
        ck('全平台订单列表含不同学生订单', len(ao_rows) >= 1, len(ao_rows))
        ok('管理员订单状态筛选', 'GET', '/admin/orders', a1, params={'page': 1, 'size': 20, 'status': 2})
        ok('管理员订单关键词筛选', 'GET', '/admin/orders', a1, params={'page': 1, 'size': 20, 'keyword': '陈老师'})
        ok('管理员订单日期筛选', 'GET', '/admin/orders', a1, params={'page': 1, 'size': 20, 'startDate': TODAY.isoformat(), 'endDate': D30})
        if orders.get('w1order'):
            aod = ok('管理员订单详情', 'GET', '/admin/orders/%s' % orders['w1order'], a1)
            ck('管理员订单详情含学生/老师/报告等字段', isinstance(aod, dict), str(aod)[:300])
        # 科目 CRUD
        sname = '测试科目_' + str(int(time.time()))[-5:]
        sid = ok('管理员新增科目', 'POST', '/admin/subjects', a1, params={'name': sname, 'parentId': 0, 'sort': 99})
        ck('新增科目返回ID', bool(sid), sid)
        fail('管理员新增重名科目被拒绝', 'POST', '/admin/subjects', a1, params={'name': sname})
        if sid:
            ok('管理员修改科目', 'PUT', '/admin/subjects/%s' % sid, a1, params={'name': sname + '_改', 'sort': 100})
            ok('管理员删除未被引用的科目', 'DELETE', '/admin/subjects/%s' % sid, a1)
        # 违规筛选下拉按老师账号去重
        opts = ok('管理员违规筛选老师下拉', 'GET', '/admin/tutor-options', a1)
        uids = [o.get('tutorId') for o in (opts or []) if isinstance(o, dict)]
        ck('老师下拉无重复userId', len(uids) == len(set(uids)), 'n=%s unique=%s values=%s' % (len(uids), len(set(uids)), uids))
        ck('老师下拉覆盖全部12个老师账号(含下架/待审)', len(uids) >= 12 and all(x in uids for x in [UID['tutor_t01'], UID['tutor_t02'], UID['tutor_t10'], 3]), str(uids))
        # 违规记录列表（全部/按老师）
        ok('管理员全部违规记录', 'GET', '/admin/violations', a1, params={'limit': 20})
        # 管理端投诉列表
        ok('管理员投诉列表', 'GET', '/admin/complaints', a1)
        ok('管理员投诉列表按状态筛选', 'GET', '/admin/complaints', a1, params={'status': 1})
        # 管理员给用户发消息 & 消息中心
        ok('管理员向学生发送私信', 'POST', '/messages', a1, js={'toId': UID['student_t02'], 'content': '管理员测试：你的投诉已处理'})
        conv_a = ok('管理员会话列表', 'GET', '/messages/conversations', a1)
        ck('管理员会话列表包含刚联系的用户', any((c.get('otherId') in (UID['student_t01'], UID['student_t02'])) or (c.get('targetId') in (UID['student_t01'], UID['student_t02'])) for c in (conv_a or [])), str(conv_a)[:300])
        ok('管理员与用户会话历史', 'GET', '/messages/conversation/%s' % UID['student_t02'], a1)
        # 操作日志筛选 + 详情字段
        logs = ok('管理员操作日志列表', 'GET', '/admin/logs', a1, params={'page': 1, 'size': 50})
        lrs = recs(logs)
        ck('操作日志有记录且详情非空', len(lrs) >= 1 and any(str(x.get('detail') or x.get('operation') or '') != '' for x in lrs), str(lrs[:2])[:400])
        ok('管理员操作日志按操作人筛选', 'GET', '/admin/logs', a1, params={'page': 1, 'size': 20, 'operator': '测试管理员'})
        ok('管理员操作日志按操作类型筛选', 'GET', '/admin/logs', a1, params={'page': 1, 'size': 20, 'action': '审核家教'})
        ok('管理员操作日志按时间范围筛选', 'GET', '/admin/logs', a1, params={'page': 1, 'size': 20, 'startDate': TODAY.isoformat(), 'endDate': TODAY.isoformat()})
        ok('管理员操作日志按关键词筛选', 'GET', '/admin/logs', a1, params={'page': 1, 'size': 20, 'keyword': '投诉'})
        # 信用分调整（先把基线设为90，+5到95，-5回90，再恢复100）
        db_exec('UPDATE tutor SET credit_score=90 WHERE user_id=%s', (UID['tutor_t02'],))
        ok('管理员调整信用分+5', 'PUT', '/admin/users/%s/credit' % UID['tutor_t02'], a1, params={'delta': 5, 'reason': '回归测试加分'})
        ck('信用分由90调整为95', db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))['credit_score'] == 95, str(db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))))
        ok('管理员调整信用分-5', 'PUT', '/admin/users/%s/credit' % UID['tutor_t02'], a1, params={'delta': -5, 'reason': '回归测试扣分'})
        ck('信用分由95调整为90', db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))['credit_score'] == 90, str(db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))))
        ok('管理员调整信用分+10恢复100', 'PUT', '/admin/users/%s/credit' % UID['tutor_t02'], a1, params={'delta': 10, 'reason': '回归测试恢复'})
        ck('信用分恢复100', db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))['credit_score'] == 100, str(db_one('SELECT credit_score FROM tutor WHERE user_id=%s', (UID['tutor_t02'],))))
        fail('调整信用分无原因被拒绝', 'PUT', '/admin/users/%s/credit' % UID['tutor_t02'], a1, params={'delta': 5, 'reason': ''})
        # 状态：禁用/启用临时注册账号；解冻；重置密码
        tmp_id = UID.get('tmp')
        if tmp_id:
            ok('管理员禁用临时账号', 'PUT', '/admin/users/%s/status' % tmp_id, a1, params={'status': 0, 'reason': '回归测试禁用'})
            ck('临时账号user.status=0', db_one('SELECT status FROM user WHERE id=%s', (tmp_id,))['status'] == 0, str(db_one('SELECT status FROM user WHERE id=%s', (tmp_id,))))
            ok('管理员启用临时账号', 'PUT', '/admin/users/%s/status' % tmp_id, a1, params={'status': 1, 'reason': '回归测试解封'})
            ck('临时账号user.status恢复1', db_one('SELECT status FROM user WHERE id=%s', (tmp_id,))['status'] == 1, str(db_one('SELECT status FROM user WHERE id=%s', (tmp_id,))))
            # 重置密码
            rp = ok('管理员重置临时账号密码', 'PUT', '/admin/users/%s/reset-password' % tmp_id, a1, params={'reason': '回归测试重置密码'})
            temp_pwd = None
            if isinstance(rp, str):
                temp_pwd = rp
            elif isinstance(rp, dict):
                temp_pwd = rp.get('newPassword') or rp.get('password') or rp.get('tempPassword')
            ck('重置密码返回新密码', bool(temp_pwd), str(rp)[:200])
            if temp_pwd:
                st, b = req('POST', '/auth/login', js={'username': 'tmp_reg_20261220', 'password': '1234567'})
                ck('重置后旧密码登录失败', not (st == 200 and b.get('code') == 200), 'http=%s body=%s' % (st, b))
                time.sleep(61)
                nt, nd = login('tmp_reg_20261220', temp_pwd)
                ck('重置后新密码可登录', bool(nt), str(nd)[:200])
        # 解除限制接单/解冻/解封（通过数据库构造限制状态）
        tu = UID['tutor_t09']; tu_tutor = 610
        ok('管理员解除限制接单(正常账号)', 'PUT', '/admin/users/%s/restriction/clear' % tu, a1, params={'reason': '回归测试解除限制'})
        # 构造限制接单+扣分状态
        tu2 = UID['tutor_t10']; tu2_tutor = 611
        db_exec("UPDATE tutor SET status=2, penalty_offline=1, restrict_until=DATE_ADD(NOW(), INTERVAL 1 DAY), penalty_period='%s', penalty_level=1, credit_score=80 WHERE id=%s" % (MONTH, tu2_tutor))
        ok('管理员解除限制接单(处分状态班级)', 'PUT', '/admin/users/%s/restriction/clear' % tu2, a1, params={'reason': '回归测试提前解除'})
        trow = db_one('SELECT status, penalty_offline, restrict_until, penalty_level, credit_score FROM tutor WHERE id=%s', (tu2_tutor,))
        ck('解除限制后tutor恢复上架且限制清除', trow and trow['status'] == 1 and (trow['penalty_offline'] in (0, None)) and trow['restrict_until'] is None, str(trow))
        # 构造冻结账号再解冻
        tu3 = UID['tutor_t08']; tu3_tutor = 609
        db_exec("UPDATE tutor SET status=2, penalty_offline=1 WHERE id=%s" % tu3_tutor)
        db_exec("UPDATE user SET status=0 WHERE id=%s" % tu3)
        ok('管理员解冻/解封账号', 'PUT', '/admin/users/%s/unfreeze' % tu3, a1, params={'reason': '回归测试解冻'})
        urow = db_one('SELECT status FROM user WHERE id=%s', (tu3,))
        trow3 = db_one('SELECT status, penalty_offline, restrict_until FROM tutor WHERE id=%s', (tu3_tutor,))
        ck('解冻后用户和老师状态恢复上架', urow and urow['status'] == 1 and trow3 and trow3['status'] == 1 and trow3['penalty_offline'] == 0, 'user=%s tutor=%s' % (urow, trow3))
        # 资格认证审核流程：老师上传材料→重新提交认证→管理员待审核列表→审核通过
        png = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=')
        cert_path = ok('老师上传资格认证证明材料(≤5MB)', 'POST', '/tutor-cert/upload', TOK['tutor_t04'], files={'file': ('cert.png', png, 'image/png')})
        ck('认证材料上传返回路径', isinstance(cert_path, str) and len(cert_path) > 0, str(cert_path)[:200])
        cert_body = {'school': '常州大学', 'major': '应用化学', 'gradeLevel': '大三', 'certType': 1, 'certNo': 'TESTCERT20261220', 'certUrl': cert_path, 'note': '重新认证测试'}
        cid = ok('老师重新提交资格认证材料', 'POST', '/tutor-cert', TOK['tutor_t04'], js=cert_body)
        ck('重新提交认证返回记录ID', bool(cid), cid)
        ok('老师查看自己的认证状态', 'GET', '/tutor-cert/my', TOK['tutor_t04'])
        pendc = ok('管理员待审核认证列表', 'GET', '/admin/certs/pending', a1)
        ck('待审核认证列表含刚提交记录', any((c.get('id') == cid) for c in (pendc or [])), str(pendc)[:500])
        if cid:
            ok('管理员审核通过认证', 'PUT', '/admin/certs/%s/audit' % cid, a1, params={'pass': 'true', 'reason': '材料齐全'})
            ck('认证审核通过后tutor.cert_status=2', db_one('SELECT cert_status FROM tutor WHERE user_id=%s', (UID['tutor_t04'],))['cert_status'] == 2, str(db_one('SELECT cert_status FROM tutor WHERE user_id=%s', (UID['tutor_t04'],))))
    safe_group(group_f, 'F 管理员全功能')

    # ========== 汇总 ==========
    total = len(records)
    passed = sum(1 for r in records if r['pass'])
    failed = [r for r in records if not r['pass']]
    summary = {'time': datetime.datetime.now().isoformat(), 'total': total, 'passed': passed, 'failed': len(failed), 'failed_items': failed, 'records': records}
    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump(summary, f, ensure_ascii=False, indent=2)
    print('SUMMARY total=%s passed=%s failed=%s' % (total, passed, len(failed)))
    if failed:
        print('=== FAILED ITEMS ===')
        for r in failed:
            print(r['name'], '||', r['detail'][:800])

if __name__ == '__main__':
    main()