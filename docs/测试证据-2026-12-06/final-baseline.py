import pymysql, json
conn=pymysql.connect(host='127.0.0.1',port=3306,user='root',password='root',database='tutor_platform',charset='utf8mb4')
cur=conn.cursor(pymysql.cursors.DictCursor)
out={}
for t in ['appointment','message','admin_log','user','tutor','evaluation']:
    cur.execute(f'SELECT COUNT(*) c FROM `{t}`'); out[t]=cur.fetchone()['c']
cur.execute('SELECT id,user_id,price,status,grade FROM tutor ORDER BY id'); out['tutors']=cur.fetchall()
cur.execute('SELECT id,username,role,status FROM user ORDER BY id'); out['users']=cur.fetchall()
print(json.dumps(out,ensure_ascii=False,indent=2,default=str))
